package net.explorviz.code.analysis.git;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.explorviz.code.analysis.FileIO;
import net.explorviz.code.analysis.exceptions.PropertyNotDefinedException;
import net.explorviz.code.analysis.service.AnalysisConfig;
import net.explorviz.code.analysis.service.LocalRepositoryService;
import net.explorviz.code.analysis.types.BranchRef;
import net.explorviz.code.analysis.types.FileDescriptor;
import net.explorviz.code.analysis.types.FileDiff;
import net.explorviz.code.analysis.types.RemoteRepositoryObject;
import net.explorviz.code.analysis.types.RenamedFile;
import net.explorviz.code.analysis.types.Triple;
import org.eclipse.jgit.api.CreateBranchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.InvalidRemoteException;
import org.eclipse.jgit.api.errors.RefNotFoundException;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.EditList;
import org.eclipse.jgit.diff.RenameDetector;
import org.eclipse.jgit.errors.AmbiguousObjectException;
import org.eclipse.jgit.errors.IncorrectObjectTypeException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.errors.RevisionSyntaxException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.EmptyProgressMonitor;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevSort;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.TreeFilter;
import org.eclipse.jgit.util.io.DisabledOutputStream;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Injectable helper class for jGit concerns. */
@ApplicationScoped
public class GitRepositoryHandler {

  private static final Logger LOGGER = LoggerFactory.getLogger(GitRepositoryHandler.class);

  /** Minimum content similarity in percent for a deleted and an added file to count as renamed. */
  private static final int RENAME_SIMILARITY_THRESHOLD = 50;

  /**
   * Maximum number of added or deleted files for which similarity-based rename detection runs. It
   * compares every deleted file with every added file, so it is bounded to keep large commits fast.
   */
  private static final int RENAME_DETECTION_LIMIT = 1000;

  @ConfigProperty(name = "explorviz.gitanalysis.remote.storage-path")
  /* default */ Optional<String> repoLocalStoragePathProperty;

  @Inject /* default */ LocalRepositoryService localRepositoryService;

  private Git git;

  /** Temporary directory of the current clone, set if no storage path is configured. */
  private Path temporaryCloneDirectory;

  private static void ensureCommitTreeParsed(final Repository repository, final RevCommit commit)
      throws IOException {
    if (commit.getTree() != null) {
      return;
    }
    try (RevWalk revWalk = new RevWalk(repository)) {
      revWalk.parseBody(commit);
    }
  }

  private static AbstractTreeIterator prepareTreeParser(
      final Repository repository, final RevCommit commit) throws IOException {
    ensureCommitTreeParsed(repository, commit);
    final RevTree tree = commit.getTree();
    final CanonicalTreeParser treeParser = new CanonicalTreeParser();
    try (ObjectReader reader = repository.newObjectReader()) {
      treeParser.reset(reader, tree.getId());
    }
    return treeParser;
  }

  /**
   * Converts a git ssh url to a https url and returns it as well as if the conversion is usable. If
   * the given url is already in https format, it will be returned as-is and the flag is set to
   * true. If the given url is in ssh format, it will be converted to https and returned and the
   * flag is set to true. If it is neither, a warning will be printed the url will get returned but
   * the flag is set to false.
   *
   * @param url the original git url
   * @return a Tuple containing a flag if the returned url should be used and the url itself
   */
  public static Map.Entry<Boolean, String> convertSshToHttps(final String url) {
    if (url.startsWith("git@")) {
      final int colonIndex = url.indexOf(':');
      if (colonIndex > "git@".length() && colonIndex < url.length() - 1) {
        final String convertedUrl =
            "https://"
                + url.substring("git@".length(), colonIndex)
                + "/"
                + url.substring(colonIndex + 1);
        if (LOGGER.isInfoEnabled()) {
          LOGGER.info("SSH URL detected, converting to HTTPS: " + convertedUrl);
        }
        return Map.entry(true, convertedUrl);
      }
    } else if (url.startsWith("ssh://git@") && url.length() > "ssh://git@".length()) {
      final String convertedUrl = "https://" + url.substring("ssh://git@".length());
      if (LOGGER.isInfoEnabled()) {
        LOGGER.info("SSH URL detected, converting to HTTPS: " + convertedUrl);
      }
      return Map.entry(true, convertedUrl);
    } else if (url.matches("^https?://\\S+(/[\\S&&[^/]]+)+(\\.git)?$")) {
      // it should not matter if it is http or https here, the user should know
      return Map.entry(true, url);
    }

    if (LOGGER.isErrorEnabled()) {
      LOGGER.error("Could not convert the url to https url.");
    }
    return Map.entry(false, url);
  }

  /**
   * Returns the remote origin Url from the given repository.
   *
   * @param repository the repository object
   * @return the remote origin Url
   */
  public static String getRemoteOriginUrl(final Repository repository) {
    return repository.getConfig().getString("remote", "origin", "url");
  }

  /**
   * Returns the string content for a file path that was modified in a commit for a given repo.
   *
   * @param blobId The {@link ObjectId}.
   * @param repo The {@link Repository}.
   * @return The stringified file content.
   * @throws IOException Thrown if JGit cannot open the Git repo.
   */
  public static String getContent(final ObjectId blobId, final Repository repo) throws IOException {
    return new String(getBytes(blobId, repo), StandardCharsets.UTF_8);
  }

  /**
   * Returns the raw bytes of a git blob.
   *
   * @param blobId The {@link ObjectId}.
   * @param repo The {@link Repository}.
   * @return The blob content.
   * @throws IOException Thrown if JGit cannot read the blob.
   */
  public static byte[] getBytes(final ObjectId blobId, final Repository repo) throws IOException {
    try (ObjectReader objectReader = repo.newObjectReader()) {
      final ObjectLoader objectLoader = objectReader.open(blobId);
      return objectLoader.getBytes();
    }
  }

  /**
   * Returns the size in bytes of a git blob without checking out the commit.
   *
   * @param blobId The {@link ObjectId}.
   * @param repo The {@link Repository}.
   * @return The blob size in bytes.
   * @throws IOException Thrown if JGit cannot read the blob.
   */
  public static long getBlobSize(final ObjectId blobId, final Repository repo) throws IOException {
    try (ObjectReader objectReader = repo.newObjectReader()) {
      return objectReader.open(blobId).getSize();
    }
  }

  /**
   * Takes a relative path and converts it to an absolute path on host system.
   *
   * @param relativePath Relative path
   * @return Absolute path derived from relative path
   */
  public static String convertRelativeToAbsolutePath(String relativePath) {
    String systemPath = System.getProperty("user.dir");
    systemPath = systemPath.replace("\\build\\classes\\java\\main", "");
    systemPath = systemPath.replace("/build/classes/java/main", "");
    String absolutePath = Paths.get(systemPath, relativePath).toString();
    LOGGER
        .atInfo()
        .addArgument(relativePath)
        .addArgument(absolutePath)
        .log("Converted relative path {} to absolute path {}");
    return absolutePath;
  }

  /**
   * Tries to download the Git {@link Repository} based on a given Url to the given.
   *
   * @param remoteRepositoryObject the {@link RemoteRepositoryObject} object containing the path and
   *     url
   * @return returns an opened git repository
   * @throws GitAPIException gets thrown if the git api encounters an error
   */
  private Repository downloadGitRepository(final RemoteRepositoryObject remoteRepositoryObject)
      throws GitAPIException, IOException {

    final Map.Entry<Boolean, String> checkedRepositoryUrl =
        convertSshToHttps(remoteRepositoryObject.getUrl());

    final String urlValue = checkedRepositoryUrl.getValue();
    String repoName = "repository";
    final int lastSlashIndex = urlValue.lastIndexOf('/');
    if (lastSlashIndex != -1 && lastSlashIndex < urlValue.length() - 1) {
      repoName = urlValue.substring(lastSlashIndex + 1);
      if (repoName.endsWith(".git")) {
        repoName = repoName.substring(0, repoName.length() - 4);
      }
    }

    String repoPath = remoteRepositoryObject.getStoragePath();
    if (remoteRepositoryObject.getStoragePath().isBlank()) {
      // A leftover of a previous analysis would otherwise never be removed.
      deleteTemporaryClone();
      this.temporaryCloneDirectory = Files.createTempDirectory("TemporaryRepository");
      repoPath = this.temporaryCloneDirectory.toAbsolutePath().resolve(repoName).toString();
      LOGGER.atInfo().addArgument(repoPath).log("No path given, repository will be cloned to: {}");
    } else if (new File(repoPath).isAbsolute()) {
      repoPath = Paths.get(repoPath, repoName).toString();
      LOGGER.atInfo().addArgument(repoPath).log("Repository will be cloned to: {}");
    } else {
      LOGGER.atInfo().log("Found local path for remote repository.");
      repoPath = GitRepositoryHandler.convertRelativeToAbsolutePath(repoPath);
      repoPath = Paths.get(repoPath, repoName).toString();
    }

    try {
      LOGGER
          .atInfo()
          .addArgument(checkedRepositoryUrl.getValue())
          .log("Cloning repository from: {}");

      FileIO.cleanDirectory(repoPath);

      final String branchToClone =
          resolveBranchToClone(remoteRepositoryObject, checkedRepositoryUrl.getValue());

      final var cloneCommand =
          Git.cloneRepository()
              .setURI(checkedRepositoryUrl.getValue())
              .setCredentialsProvider(remoteRepositoryObject.getCredentialsProvider())
              .setDirectory(new File(repoPath))
              .setCloneAllBranches(remoteRepositoryObject.isCloneAllBranches())
              // JGit polls the monitor while fetching and checking out, which aborts the clone.
              .setProgressMonitor(
                  new EmptyProgressMonitor() {
                    @Override
                    public boolean isCancelled() {
                      return remoteRepositoryObject.getCancellationCheck().getAsBoolean();
                    }
                  })
              .setBranch(branchToClone != null ? branchToClone : Constants.HEAD);

      if (remoteRepositoryObject.isCloneAllBranches()) {
        LOGGER.atInfo().log("Cloning all branches");
      } else if (branchToClone != null) {
        cloneCommand.setBranchesToClone(
            Collections.singletonList(Constants.R_HEADS + branchToClone));
        LOGGER
            .atInfo()
            .addArgument(branchToClone)
            .log("Performing single-branch clone for branch: {}");
      }

      // Apply shallow clone if depth is specified
      if (remoteRepositoryObject.getCloneDepth() != null
          && remoteRepositoryObject.getCloneDepth() > 0) {
        cloneCommand.setDepth(remoteRepositoryObject.getCloneDepth());
        LOGGER
            .atInfo()
            .addArgument(remoteRepositoryObject.getCloneDepth())
            .log("Performing shallow clone with depth: {}");
      }

      this.git = cloneCommand.call();
      return this.git.getRepository();
    } catch (TransportException te) {
      deleteTemporaryClone();
      if (!checkedRepositoryUrl.getKey()) {
        throw (MalformedURLException)
            new MalformedURLException(checkedRepositoryUrl.getValue()).initCause(te);
      }

      if (LOGGER.isErrorEnabled()) {
        if (te.getMessage().contains("not found in upstream")) {
          LOGGER.error("Transport Exception thrown, branch not found");
        } else if (te.getMessage().contains("no CredentialsProvider")) {
          LOGGER.error("Transport Exception thrown, repository is private, no credentials given");
        } else if (te.getMessage().contains("not authorized")) {
          LOGGER.error("Transport Exception thrown, credential are wrong");
        } else {
          LOGGER.error("Transport Exception thrown: " + te.getMessage());
        }
      }
      throw te;
    } catch (InvalidRemoteException e) {
      deleteTemporaryClone();
      if (LOGGER.isErrorEnabled()) {
        LOGGER.error("The repository's Url seems not right, no git repository was found there.");
      }
      throw e;
    } catch (GitAPIException | IOException | RuntimeException e) {
      // E.g. a clone that was aborted through the cancellation check.
      deleteTemporaryClone();
      throw e;
    }
  }

  /**
   * Deletes the temporary directory the repository was cloned to, if there is one. Must only be
   * called once the repository has been closed.
   */
  public void deleteTemporaryClone() {
    final Path directory = this.temporaryCloneDirectory;
    if (directory == null) {
      return;
    }
    this.temporaryCloneDirectory = null;
    try {
      FileIO.deleteDirectory(directory);
      LOGGER.atInfo().addArgument(directory).log("Deleted temporary clone: {}");
    } catch (IOException e) {
      LOGGER.atWarn().addArgument(directory).setCause(e).log("Could not delete temporary clone {}");
    }
  }

  private String resolveBranchToClone(
      final RemoteRepositoryObject remoteRepositoryObject, final String repositoryUrl)
      throws GitAPIException {
    final String configuredBranch = remoteRepositoryObject.getBranchName();
    if (!configuredBranch.isBlank()) {
      return configuredBranch;
    }
    return resolveRemoteDefaultBranch(
        repositoryUrl, remoteRepositoryObject.getCredentialsProvider());
  }

  private String resolveRemoteDefaultBranch(
      final String repositoryUrl, final CredentialsProvider credentialsProvider)
      throws GitAPIException {
    final Collection<Ref> refs =
        Git.lsRemoteRepository()
            .setRemote(repositoryUrl)
            .setCredentialsProvider(credentialsProvider)
            .call();
    for (final Ref ref : refs) {
      if (Constants.HEAD.equals(ref.getName()) && ref.isSymbolic()) {
        final String branchName = Repository.shortenRefName(ref.getTarget().getName());
        LOGGER
            .atInfo()
            .addArgument(branchName)
            .log("No branch configured, using remote default branch: {}");
        return branchName;
      }
    }
    LOGGER.atWarn().log("Could not resolve remote default branch; falling back to HEAD");
    return null;
  }

  /**
   * Tries to open the Git {@link Repository} based on a given folderPath.
   *
   * @param repositoryPath the system path of the local Repository
   * @return returns an opened git {@link Repository}
   * @throws IOException gets thrown if JGit cannot open the Git repository.
   */
  private Repository openGitRepository(final String repositoryPath, final String branchName)
      throws IOException, GitAPIException {

    final File localRepositoryDirectory = new File(repositoryPath);

    if (!localRepositoryDirectory.isDirectory()) {
      LOGGER.error("Given path is not a directory.");
      throw new NotDirectoryException(repositoryPath);
    }

    // Fails with a RepositoryNotFoundException for empty and other non-repository directories.
    this.git = Git.open(localRepositoryDirectory);
    if (!branchName.isBlank()) {
      try {
        if ("true".equals(System.getenv("GITLAB_CI"))
            || this.git.getRepository().findRef("refs/heads/" + branchName) == null) {
          this.git
              .checkout()
              .setName(branchName)
              .setCreateBranch(true)
              .setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.TRACK)
              .setStartPoint("origin/" + branchName)
              .call();
        } else {
          this.git.checkout().setName(branchName).call();
        }
      } catch (RefNotFoundException e) {
        if (LOGGER.isErrorEnabled()) {
          LOGGER.error("The given branch name <{}> was not found", branchName);
        }
        throw e;
      }
    }
    return this.git.getRepository();
  }

  /**
   * Returns a Git {@link Repository} object by opening the repository found at {@code
   * localRepositoryPath}. <br>
   * If {@code localRepositoryPath} is empty, the repository gets cloned based on data defined in
   * {@code remoteRepositoryObject} and the opened repository gets returned.
   *
   * @param localRepositoryPath the system path of the local Repository
   * @param remoteRepositoryObject the {@link RemoteRepositoryObject} object containing the path and
   *     url
   * @return returns an opened Git {@link Repository}
   * @throws IOException gets thrown if the path is not accessible or does not point to a folder
   * @throws GitAPIException gets thrown if the git api encounters an error
   */
  public Repository getGitRepository(
      final String localRepositoryPath, final RemoteRepositoryObject remoteRepositoryObject)
      throws IOException, GitAPIException {

    if (localRepositoryPath.isBlank()) {
      LOGGER.atInfo().log("No local repository given, using remote");
      return this.downloadGitRepository(remoteRepositoryObject);
    } else if (new File(localRepositoryPath).isAbsolute()) {
      return this.openGitRepository(localRepositoryPath, remoteRepositoryObject.getBranchName());
    } else {
      String absolutePath =
          localRepositoryService.resolveRelativeRepositoryPath(localRepositoryPath).toString();
      return this.openGitRepository(absolutePath, remoteRepositoryObject.getBranchName());
    }
  }

  /**
   * Returns a Git {@link Repository} object by using the parameters set in the
   * application.properties.<br>
   * The local repository defined in {@code explorviz.gitanalysis.local.storage-path} will be used.
   * <br>
   * If {@code explorviz.gitanalysis.local.storage-path} is empty, the repository defined in {@code
   * explorviz.gitanalysis.remote.url} will be cloned to the location {@code
   * explorviz.gitanalysis.remote.storage-path}.<br>
   * If no storage path is given, a temporary directory will be created. <br>
   * The branch given in {@code explorviz.gitanalysis.branch} will be used if present, otherwise the
   * default (remote) or current (local) will be used.
   *
   * @param config the analysis config
   * @return an opened Git {@link Repository}
   * @throws PropertyNotDefinedException gets thrown if a needed property is not present
   * @throws GitAPIException gets thrown if the git api encounters an error
   * @throws IOException gets thrown if JGit cannot open the Git repository.
   */
  public Repository getGitRepository(AnalysisConfig config)
      throws PropertyNotDefinedException, GitAPIException, IOException {
    return getGitRepository(config, () -> false);
  }

  /**
   * Like {@link #getGitRepository(AnalysisConfig)}, but a clone of a remote repository is aborted
   * with an exception once {@code cancellationCheck} returns true.
   *
   * @param config the analysis config
   * @param cancellationCheck polled while cloning, returns true if the clone should be aborted
   * @return an opened Git {@link Repository}
   * @throws PropertyNotDefinedException gets thrown if a needed property is not present
   * @throws GitAPIException gets thrown if the git api encounters an error
   * @throws IOException gets thrown if JGit cannot open the Git repository.
   */
  public Repository getGitRepository(
      final AnalysisConfig config, final BooleanSupplier cancellationCheck)
      throws PropertyNotDefinedException, GitAPIException, IOException {
    if (config.repoPath().isEmpty() && config.repoRemoteUrl().isEmpty()) {
      throw new PropertyNotDefinedException("explorviz.gitanalysis.remote.url");
    }

    final CredentialsProvider credentialsProvider;
    if (config.gitUsername().isEmpty() || config.gitPassword().isEmpty()) {
      credentialsProvider = CredentialsProvider.getDefault();
    } else {
      credentialsProvider =
          new UsernamePasswordCredentialsProvider(
              config.gitUsername().get(), config.gitPassword().get());
    }

    final Integer depth =
        config.commitAnalysisLimit().isPresent() ? config.commitAnalysisLimit().get() + 1 : null;

    final RemoteRepositoryObject remoteRepositoryObject =
        new RemoteRepositoryObject(
            config.repoRemoteUrl().orElse(""),
            repoLocalStoragePathProperty.orElse(""),
            credentialsProvider,
            config.branch().orElse(""),
            depth);
    remoteRepositoryObject.setCancellationCheck(cancellationCheck);
    remoteRepositoryObject.setCloneAllBranches(config.analyzeAllBranches());
    return getGitRepository(config.repoPath().orElse(""), remoteRepositoryObject);
  }

  /**
   * Returns the changed filenames between two given commits.
   *
   * @param repository the current repository
   * @param oldCommit the old commit, as a baseline for the difference calculation
   * @param newCommit the new commit, gets checked against the old commit
   * @param pathRestrictions comma separated path restrictions, see {@link
   *     PathRestrictionTreeFilter}
   * @return the added, modified, deleted and renamed files
   * @throws IOException thrown if files are not available
   */
  public FileDiff listDiff(
      final Repository repository,
      final Optional<RevCommit> oldCommit,
      final RevCommit newCommit,
      final String pathRestrictions)
      throws IOException {
    if (pathRestrictions == null || pathRestrictions.isEmpty()) {
      return listDiff(repository, oldCommit, newCommit, new ArrayList<>());
    }
    return listDiff(repository, oldCommit, newCommit, Arrays.asList(pathRestrictions.split(",")));
  }

  /**
   * Returns the changed filenames between two given commits.
   *
   * @param repository the current repository
   * @param oldCommit the old commit, as a baseline for the difference calculation
   * @param newCommit the new commit, gets checked against the old commit
   * @param pathRestrictions path restrictions, see {@link PathRestrictionTreeFilter}
   * @return the added, modified, deleted and renamed files. A rename is additionally listed as a
   *     deletion of the old and an addition of the new file, see {@link FileDiff}.
   * @throws IOException thrown if files are not available
   */
  public FileDiff listDiff(
      final Repository repository,
      final Optional<RevCommit> oldCommit,
      final RevCommit newCommit,
      final List<String> pathRestrictions)
      throws IOException {
    final TreeFilter filter = PathRestrictionTreeFilter.create(pathRestrictions);
    final FileDiff fileDiff =
        new FileDiff(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());

    if (oldCommit.isEmpty()) {
      fileDiff.added().addAll(listFilesInCommit(repository, newCommit, filter));
      return fileDiff;
    }

    try (DiffFormatter diffFormatter = createRenameDetectingDiffFormatter(repository, filter)) {
      final List<DiffEntry> entries =
          diffFormatter.scan(
              prepareTreeParser(repository, oldCommit.get()),
              prepareTreeParser(repository, newCommit));
      for (final DiffEntry entry : entries) {
        collectDiffEntry(diffFormatter, entry, fileDiff);
      }
    }
    return fileDiff;
  }

  /**
   * Creates a formatter that pairs deleted and added files into renames.
   *
   * <p>Detection is configured explicitly rather than inherited from the repository's {@code
   * diff.renames} setting, so that results do not depend on the user's local git configuration.
   * Files with identical content are always paired; the more expensive similarity matching is
   * skipped by JGit if more than {@link #RENAME_DETECTION_LIMIT} files are added or deleted.
   */
  private static DiffFormatter createRenameDetectingDiffFormatter(
      final Repository repository, final TreeFilter filter) {
    final DiffFormatter diffFormatter = new DiffFormatter(DisabledOutputStream.INSTANCE);
    diffFormatter.setRepository(repository);
    diffFormatter.setPathFilter(filter);
    diffFormatter.setDetectRenames(true);
    final RenameDetector renameDetector = diffFormatter.getRenameDetector();
    renameDetector.setRenameScore(RENAME_SIMILARITY_THRESHOLD);
    renameDetector.setRenameLimit(RENAME_DETECTION_LIMIT);
    return diffFormatter;
  }

  private static void collectDiffEntry(
      final DiffFormatter diffFormatter, final DiffEntry entry, final FileDiff fileDiff)
      throws IOException {
    if (entry.getChangeType() == DiffEntry.ChangeType.DELETE) {
      // Line modifications of deleted files are never reported, so skip loading and diffing the
      // old blob.
      fileDiff.deleted().add(describeOldFile(entry, null));
      return;
    }

    final Triple<Integer, Integer, Integer> modifications =
        countModifications(diffFormatter.toFileHeader(entry).toEditList());

    switch (entry.getChangeType()) {
      case ADD, COPY -> fileDiff.added().add(describeNewFile(entry, modifications));
      case MODIFY -> fileDiff.modified().add(describeNewFile(entry, modifications));
      case DELETE -> throw new IllegalStateException("Deleted files are handled above");
      case RENAME -> {
        final FileDescriptor oldFile = describeOldFile(entry, modifications);
        final FileDescriptor newFile = describeNewFile(entry, modifications);
        fileDiff.deleted().add(oldFile);
        fileDiff.added().add(newFile);
        fileDiff.renamed().add(new RenamedFile(oldFile, newFile, entry.getScore()));
      }
      default ->
          throw new IllegalStateException("Unsupported change type: " + entry.getChangeType());
    }
  }

  private static FileDescriptor describeNewFile(
      final DiffEntry entry, final Triple<Integer, Integer, Integer> modifications) {
    return describeFile(entry.getNewId().toObjectId(), entry.getNewPath(), modifications);
  }

  private static FileDescriptor describeOldFile(
      final DiffEntry entry, final Triple<Integer, Integer, Integer> modifications) {
    return describeFile(entry.getOldId().toObjectId(), entry.getOldPath(), modifications);
  }

  private static FileDescriptor describeFile(
      final ObjectId objectId,
      final String path,
      final Triple<Integer, Integer, Integer> modifications) {
    final String fileName = path.substring(path.lastIndexOf('/') + 1);
    return new FileDescriptor(objectId, fileName, path, modifications);
  }

  private static Triple<Integer, Integer, Integer> countModifications(final EditList editList) {
    int modifiedLines = 0;
    int addedLines = 0;
    int deletedLines = 0;
    for (final Edit edit : editList) {
      if (edit.getBeginA() == edit.getEndA() && edit.getBeginB() < edit.getEndB()) {
        // insert edit
        addedLines += edit.getLengthB();
      } else if (edit.getBeginA() < edit.getEndA() && edit.getBeginB() == edit.getEndB()) {
        // delete edit
        deletedLines += edit.getLengthA();
      } else if (edit.getBeginA() < edit.getEndA() && edit.getBeginB() < edit.getEndB()) {
        modifiedLines += edit.getLengthB();
      }
    }
    return new Triple<>(modifiedLines, addedLines, deletedLines);
  }

  /**
   * Returns all files of a commit within the given path restrictions.
   *
   * @param repository the current repository
   * @param commit the commit to get the list of files for
   * @param pathRestrictions path restrictions, see {@link PathRestrictionTreeFilter}; if empty, all
   *     files of the commit are returned
   * @return the files of the commit within the path restrictions
   * @throws IOException thrown if files are not available
   */
  public List<FileDescriptor> listFilesInCommit(
      final Repository repository, final RevCommit commit, final List<String> pathRestrictions)
      throws IOException {
    return listFilesInCommit(
        repository, commit, PathRestrictionTreeFilter.create(pathRestrictions));
  }

  /**
   * Returns all files of a commit within the given path restrictions.
   *
   * @param repository the current repository
   * @param commit the commit to get the list of files for
   * @param pathRestrictions comma separated path restrictions, see {@link
   *     PathRestrictionTreeFilter}
   * @return the files of the commit within the path restrictions
   * @throws IOException thrown if files are not available
   */
  public List<FileDescriptor> listFilesInCommit(
      final Repository repository, final RevCommit commit, final String pathRestrictions)
      throws IOException {
    return listFilesInCommit(repository, commit, Arrays.asList(pathRestrictions.split(",")));
  }

  private List<FileDescriptor> listFilesInCommit(
      final Repository repository, final RevCommit commit, final TreeFilter filter)
      throws IOException {
    ensureCommitTreeParsed(repository, commit);
    final List<FileDescriptor> objectIdList = new ArrayList<>();
    try (final TreeWalk treeWalk = new TreeWalk(repository)) {
      treeWalk.addTree(commit.getTree());
      treeWalk.setRecursive(true);
      treeWalk.setFilter(filter);
      while (treeWalk.next()) {
        objectIdList.add(
            new FileDescriptor(
                treeWalk.getObjectId(0), treeWalk.getNameString(), treeWalk.getPathString()));
      }
      LOGGER.atDebug().addArgument(objectIdList.size()).log("Discovered {} files in commit tree");
    }
    if (objectIdList.isEmpty() && filter != TreeFilter.ALL) {
      LOGGER
          .atWarn()
          .addArgument(commit.getName())
          .addArgument(filter)
          .log("No file of commit {} matches the path restrictions {}");
    }
    return objectIdList;
  }

  /**
   * Checks if the given commit is not part of the given branch.
   *
   * @param repository the current repository
   * @param commitId the id of the commit, may be abbreviated; an empty optional or a blank id is
   *     always reachable
   * @param branch the branch name, full ref name or commit id of the branch tip
   * @return {@code true} if the commit does not exist locally or is no ancestor of the branch tip
   * @throws IOException thrown if the repository cannot be read
   */
  public boolean isUnreachableCommit(
      final Repository repository, final Optional<String> commitId, final String branch)
      throws IOException {
    return commitId.isPresent() && !isReachableCommit(repository, commitId.get(), branch);
  }

  /**
   * Checks if the given commit is part of the given branch, i.e. an ancestor of its tip or the tip
   * itself.
   *
   * @param repository the current repository
   * @param commitId the id of the commit, may be abbreviated; a blank id is always reachable
   * @param branch the branch name, full ref name or commit id of the branch tip, so that a detached
   *     {@code HEAD} works as well
   * @return {@code false} if the commit does not exist locally or is no ancestor of the branch tip
   * @throws IOException thrown if the repository cannot be read
   */
  public boolean isReachableCommit(
      final Repository repository, final String commitId, final String branch) throws IOException {
    if (commitId == null || commitId.isBlank()) {
      return true;
    }
    final ObjectId commit = resolveExistingCommit(repository, commitId);
    final ObjectId tip = resolveExistingCommit(repository, branch);
    if (commit == null || tip == null) {
      return false;
    }
    try (RevWalk revWalk = new RevWalk(repository)) {
      return revWalk.isMergedInto(revWalk.parseCommit(commit), revWalk.parseCommit(tip));
    }
  }

  /**
   * Resolves a revision to a commit that exists in the local object database, or {@code null}.
   * Missing objects, e.g. outside a shallow clone, and malformed or ambiguous ids yield {@code
   * null}.
   */
  private static ObjectId resolveExistingCommit(final Repository repository, final String revision)
      throws IOException {
    final ObjectId objectId;
    try {
      objectId = repository.resolve(revision);
    } catch (RevisionSyntaxException | AmbiguousObjectException e) {
      return null;
    }
    if (objectId == null || !repository.getObjectDatabase().has(objectId)) {
      return null;
    }
    try (RevWalk revWalk = new RevWalk(repository)) {
      revWalk.parseCommit(objectId);
      return objectId;
    } catch (IncorrectObjectTypeException | MissingObjectException e) {
      return null;
    }
  }

  /**
   * Lists the branches of the repository: all local branches, followed by the remote-tracking
   * branches that have no local branch of the same name. Remote-tracking branches of {@code origin}
   * take precedence over those of other remotes. This also covers fresh clones, in which only the
   * checked out branch exists locally.
   *
   * @param repository the current repository
   * @return the branches, sorted by name within each group, each with a unique {@link
   *     BranchRef#name()}
   * @throws IOException thrown if the repository cannot be read
   */
  public List<BranchRef> listBranches(final Repository repository) throws IOException {
    final Map<String, BranchRef> branchesByName = new LinkedHashMap<>();
    collectBranches(repository, Constants.R_HEADS, false, branchesByName);
    collectBranches(
        repository,
        Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME + "/",
        false,
        branchesByName);
    collectBranches(repository, Constants.R_REMOTES, true, branchesByName);
    return new ArrayList<>(branchesByName.values());
  }

  private static void collectBranches(
      final Repository repository,
      final String refPrefix,
      final boolean prefixIsFollowedByRemoteName,
      final Map<String, BranchRef> branchesByName)
      throws IOException {
    final List<Ref> refs = new ArrayList<>(repository.getRefDatabase().getRefsByPrefix(refPrefix));
    refs.sort(Comparator.comparing(Ref::getName));
    for (final Ref ref : refs) {
      String name = ref.getName().substring(refPrefix.length());
      if (prefixIsFollowedByRemoteName) {
        final int remoteNameEnd = name.indexOf('/');
        if (remoteNameEnd < 0) {
          continue;
        }
        name = name.substring(remoteNameEnd + 1);
      }
      // A remote's HEAD is an alias of its default branch; refs of unborn branches have no commit.
      if (ref.isSymbolic() || ref.getObjectId() == null || Constants.HEAD.equals(name)) {
        continue;
      }
      branchesByName.putIfAbsent(name, new BranchRef(name, ref.getName(), ref.getObjectId()));
    }
  }

  /**
   * Configures a {@link RevWalk} to traverse commits reachable from the branch tip and emit them in
   * topological order (oldest first, every parent before its children), matching {@code git
   * rev-list --topo-order --reverse}.
   *
   * @param firstParentCommitsOnly when {@code true}, only follow first-parent links so merged
   *     feature-branch commits are excluded
   */
  public void configureBranchRevWalk(
      final RevWalk revWalk,
      final Repository repository,
      final String branchRef,
      final boolean firstParentCommitsOnly)
      throws IOException {
    configureBranchRevWalk(revWalk, repository, branchRef, List.of(), firstParentCommitsOnly);
  }

  /**
   * Configures a {@link RevWalk} like {@link #configureBranchRevWalk(RevWalk, Repository, String,
   * boolean)}, but only emits commits that are not reachable from {@code excludedRef}, matching
   * {@code git rev-list --topo-order --reverse excludedRef..tipRef}.
   *
   * @param tipRef the newest commit (or branch) of the walk
   * @param excludedRef the commit whose ancestors (including itself) are excluded, may be {@code
   *     null}
   * @param firstParentCommitsOnly when {@code true}, only follow first-parent links so merged
   *     feature-branch commits are excluded
   */
  public void configureBranchRevWalk(
      final RevWalk revWalk,
      final Repository repository,
      final String tipRef,
      final String excludedRef,
      final boolean firstParentCommitsOnly)
      throws IOException {
    configureBranchRevWalk(
        revWalk,
        repository,
        tipRef,
        excludedRef == null ? List.of() : List.of(excludedRef),
        firstParentCommitsOnly);
  }

  /**
   * Configures a {@link RevWalk} like {@link #configureBranchRevWalk(RevWalk, Repository, String,
   * boolean)}, but only emits commits that are not reachable from any of the {@code excludedRefs},
   * matching {@code git rev-list --topo-order --reverse tipRef ^excludedRef...}.
   *
   * @param tipRef the newest commit (or branch) of the walk
   * @param excludedRefs the commits whose ancestors (including themselves) are excluded; blank
   *     entries are ignored
   * @param firstParentCommitsOnly when {@code true}, only follow first-parent links so merged
   *     feature-branch commits are excluded
   */
  public void configureBranchRevWalk(
      final RevWalk revWalk,
      final Repository repository,
      final String tipRef,
      final Collection<String> excludedRefs,
      final boolean firstParentCommitsOnly)
      throws IOException {
    // RevWalk#sort(RevSort) replaces all previously selected strategies, so REVERSE must be added.
    revWalk.sort(RevSort.TOPO);
    revWalk.sort(RevSort.REVERSE, true);
    if (firstParentCommitsOnly) {
      revWalk.setFirstParent(true);
    }

    LOGGER.atTrace().addArgument(tipRef).log("Walking branch: {}");

    revWalk.markStart(revWalk.parseCommit(resolveCommitId(repository, tipRef)));
    for (final String excludedRef : excludedRefs) {
      if (excludedRef != null && !excludedRef.isBlank()) {
        revWalk.markUninteresting(revWalk.parseCommit(resolveCommitId(repository, excludedRef)));
      }
    }
  }

  private static ObjectId resolveCommitId(final Repository repository, final String ref)
      throws IOException {
    final ObjectId commitId = repository.resolve(ref);
    if (commitId == null) {
      throw new IOException("Commit or branch not found: " + ref);
    }
    return commitId;
  }
}
