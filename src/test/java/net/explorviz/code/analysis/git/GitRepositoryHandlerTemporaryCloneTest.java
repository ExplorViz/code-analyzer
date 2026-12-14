package net.explorviz.code.analysis.git;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.explorviz.code.analysis.types.BranchRef;
import net.explorviz.code.analysis.types.RemoteRepositoryObject;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Repository;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests that clones without a configured storage path do not pile up in the temp folder. */
class GitRepositoryHandlerTemporaryCloneTest {

  @TempDir Path sourceDir;

  private final GitRepositoryHandler handler = new GitRepositoryHandler();

  @Test
  void deletesTemporaryCloneAfterUse() throws Exception {
    final String branch;
    try (Git git = Git.init().setDirectory(sourceDir.toFile()).call()) {
      git.commit().setMessage("init").setAllowEmpty(true).call();
      branch = git.getRepository().getBranch();
    }

    final Path temporaryCloneDirectory;
    try (Repository repository =
        handler.getGitRepository(
            "", new RemoteRepositoryObject(sourceDir.toUri().toString(), "", branch))) {
      temporaryCloneDirectory = repository.getWorkTree().toPath().getParent();
      Assertions.assertTrue(
          temporaryCloneDirectory.getFileName().toString().startsWith("TemporaryRepository"));
    }

    handler.deleteTemporaryClone();

    Assertions.assertFalse(Files.exists(temporaryCloneDirectory));
  }

  @Test
  void clonesOnlyTheAnalyzedBranchUnlessAllBranchesAreRequested() throws Exception {
    final String branch;
    try (Git git = Git.init().setDirectory(sourceDir.toFile()).call()) {
      git.commit().setMessage("init").setAllowEmpty(true).call();
      branch = git.getRepository().getBranch();
      git.branchCreate().setName("feature/a").call();
      git.branchCreate().setName("other").call();
    }

    final RemoteRepositoryObject remote =
        new RemoteRepositoryObject(sourceDir.toUri().toString(), "", "");
    try (Repository repository = handler.getGitRepository("", remote)) {
      Assertions.assertEquals(List.of(branch), branchNames(repository));
    }

    remote.setCloneAllBranches(true);
    try (Repository repository = handler.getGitRepository("", remote)) {
      Assertions.assertEquals(branch, repository.getBranch());
      // The checked out branch is local, the others are remote-tracking branches.
      Assertions.assertEquals(List.of(branch, "feature/a", "other"), branchNames(repository));
    }
    handler.deleteTemporaryClone();
  }

  private List<String> branchNames(final Repository repository) throws Exception {
    return handler.listBranches(repository).stream().map(BranchRef::name).toList();
  }

  @Test
  void deletesTemporaryCloneWhenCloningFails() throws Exception {
    final Path missingRepository = sourceDir.resolve("missing");
    final long before = countTemporaryClones();

    Assertions.assertThrows(
        GitAPIException.class,
        () ->
            handler.getGitRepository(
                "", new RemoteRepositoryObject(missingRepository.toUri().toString(), "", "main")));

    Assertions.assertEquals(before, countTemporaryClones());
  }

  @Test
  void abortsCloneWhenCancelled() throws Exception {
    try (Git git = Git.init().setDirectory(sourceDir.toFile()).call()) {
      Files.writeString(sourceDir.resolve("file.txt"), "content");
      git.add().addFilepattern("file.txt").call();
      git.commit().setMessage("init").call();
    }
    final RemoteRepositoryObject remote =
        new RemoteRepositoryObject(sourceDir.toUri().toString(), "", "");
    remote.setCancellationCheck(() -> true);
    final long before = countTemporaryClones();

    Assertions.assertThrows(Exception.class, () -> handler.getGitRepository("", remote));

    Assertions.assertEquals(before, countTemporaryClones());
  }

  private static long countTemporaryClones() throws Exception {
    final Path tempRoot = Path.of(System.getProperty("java.io.tmpdir"));
    try (var entries = Files.list(tempRoot)) {
      return entries
          .filter(path -> path.getFileName().toString().startsWith("TemporaryRepository"))
          .count();
    }
  }
}
