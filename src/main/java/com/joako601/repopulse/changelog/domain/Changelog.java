package com.joako601.repopulse.changelog.domain;

import com.joako601.repopulse.shared.CommitType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Changes merged since the last version.
 *
 * @param previous        last version; null if there is none
 * @param changes         in the order they were merged
 * @param unlinkedCommits commits of the main branch that belong to no known pull request, such as direct
 *                        pushes. With rebase merges it also counts all but the last commit of each pull
 *                        request, since GitHub only links that one. Null when there is no previous version
 */
public record Changelog(SemanticVersion previous, List<Change> changes, Integer unlinkedCommits) {

    /** A pull request merged into the main branch. */
    public record MergedPullRequest(int number, String title, boolean breaking, String mergeCommit) {
    }

    /** @param parents the first one is the previous commit of the branch; others come from merges */
    public record Commit(String sha, List<String> parents) {
    }

    public Changelog {
        changes = List.copyOf(changes);
    }

    /** Everything merged so far, for a repository without versions. */
    public static Changelog first(List<MergedPullRequest> pullRequests) {
        return new Changelog(null, pullRequests.stream().map(Changelog::toChange).toList(), null);
    }

    /**
     * @param head    last commit of the main branch
     * @param commits those reachable from {@code head} but not from the previous version
     */
    public static Changelog since(SemanticVersion previous, String head, Collection<Commit> commits,
            List<MergedPullRequest> pullRequests) {
        Map<String, Commit> bySha = new HashMap<>();
        commits.forEach(commit -> bySha.put(commit.sha(), commit));
        List<MergedPullRequest> included = pullRequests.stream()
                .filter(pr -> bySha.containsKey(pr.mergeCommit()))
                .toList();

        // Follow the main branch itself: commits that came in through a merge are part of its pull request.
        Set<String> linked = new HashSet<>(included.stream().map(MergedPullRequest::mergeCommit).toList());
        int unlinked = 0;
        Commit commit = bySha.get(head);
        while (commit != null) {
            if (!linked.contains(commit.sha())) {
                unlinked++;
            }
            commit = commit.parents().isEmpty() ? null : bySha.get(commit.parents().getFirst());
        }
        return new Changelog(previous, included.stream().map(Changelog::toChange).toList(), unlinked);
    }

    private static Change toChange(MergedPullRequest pr) {
        return Change.of(pr.number(), pr.title(), pr.breaking());
    }

    /** Empty when there is nothing to release. */
    public Optional<SemanticVersion> nextVersion() {
        if (changes.isEmpty()) {
            return Optional.empty();
        }
        if (previous == null) {
            return Optional.of(SemanticVersion.FIRST);
        }
        return Optional.of(previous.next(changes.stream().anyMatch(Change::breaking),
                changes.stream().anyMatch(change -> change.type() == CommitType.FEAT)));
    }

    /** Changes by section, without empty ones. */
    public Map<Section, List<Change>> sections() {
        Map<Section, List<Change>> sections = new EnumMap<>(Section.class);
        changes.forEach(change -> sections.computeIfAbsent(change.section(), section -> new ArrayList<>()).add(change));
        return sections;
    }
}
