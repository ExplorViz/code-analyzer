package net.explorviz.code.analysis.types;

import org.eclipse.jgit.lib.ObjectId;

/**
 * A branch of a repository.
 *
 * @param name the short name, e.g. {@code feature/x}, also for remote-tracking branches
 * @param fullName the full ref name, e.g. {@code refs/heads/feature/x} or {@code
 *     refs/remotes/origin/feature/x}
 * @param tip the id of the newest commit of the branch
 */
public record BranchRef(String name, String fullName, ObjectId tip) {}
