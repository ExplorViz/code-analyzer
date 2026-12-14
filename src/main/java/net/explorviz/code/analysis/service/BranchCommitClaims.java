package net.explorviz.code.analysis.service;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.AnyObjectId;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;

/**
 * Assigns every commit to exactly one branch when several branches of a repository are analyzed.
 *
 * <p>Branches claim their commits one after another. A branch claims the commits of its history
 * that no earlier branch has claimed, so a commit that is part of several branches belongs to the
 * branch that is analyzed first. The history of a branch is its first-parent chain when only
 * first-parent commits are analyzed, and all of its ancestors otherwise. Either way, with every
 * claimed commit the remaining history behind it is claimed as well, so that a traversal can stop
 * at the first commit that is already claimed.
 */
final class BranchCommitClaims {

  private final boolean firstParentCommitsOnly;
  private final Set<ObjectId> claimedCommits = new HashSet<>();

  /* package */ BranchCommitClaims(final boolean firstParentCommitsOnly) {
    this.firstParentCommitsOnly = firstParentCommitsOnly;
  }

  /** Returns whether the commit is claimed by one of the branches so far. */
  /* package */ boolean isClaimed(final AnyObjectId commitId) {
    return claimedCommits.contains(commitId);
  }

  /**
   * Claims the commits of the history of {@code tip} that are not claimed yet.
   *
   * @param revWalk used to read the commits; it may be reused for further claims
   * @param tip the newest commit of the branch
   * @return the claimed commits and where the history ran into commits of earlier branches
   * @throws IOException thrown if a commit cannot be read
   */
  /* package */ Claim claim(final RevWalk revWalk, final AnyObjectId tip) throws IOException {
    final Set<ObjectId> claimed = new LinkedHashSet<>();
    final Set<ObjectId> boundary = new LinkedHashSet<>();
    final Deque<RevCommit> pending = new ArrayDeque<>();
    pending.push(revWalk.lookupCommit(tip));

    while (!pending.isEmpty()) {
      final RevCommit commit = pending.pop();
      final ObjectId commitId = commit.copy();
      if (claimedCommits.contains(commitId)) {
        // Histories that join again reach commits that were claimed just now.
        if (!claimed.contains(commitId)) {
          boundary.add(commitId);
        }
        continue;
      }
      try {
        // Commits at the boundary of a shallow clone are parsed without parents.
        revWalk.parseHeaders(commit);
      } catch (MissingObjectException e) {
        continue;
      }
      claimedCommits.add(commitId);
      claimed.add(commitId);

      final int parentCount =
          firstParentCommitsOnly ? Math.min(1, commit.getParentCount()) : commit.getParentCount();
      for (int parentIndex = 0; parentIndex < parentCount; parentIndex++) {
        pending.push(commit.getParent(parentIndex));
      }
    }
    return new Claim(new ArrayList<>(claimed), new ArrayList<>(boundary));
  }

  /**
   * The result of claiming the commits of a branch.
   *
   * @param commits the commits that now belong to the branch
   * @param boundary the commits of earlier branches at which the history of the branch ended, i.e.
   *     the already claimed parents of {@code commits}
   */
  /* package */ record Claim(List<ObjectId> commits, List<ObjectId> boundary) {}
}
