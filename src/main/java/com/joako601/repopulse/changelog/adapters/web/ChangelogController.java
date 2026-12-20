package com.joako601.repopulse.changelog.adapters.web;

import com.joako601.repopulse.changelog.application.ChangelogService;
import com.joako601.repopulse.changelog.application.ChangelogService.Unreleased;
import com.joako601.repopulse.changelog.domain.Change;
import com.joako601.repopulse.changelog.domain.Changelog;
import com.joako601.repopulse.changelog.domain.ReleaseNotes;
import com.joako601.repopulse.changelog.domain.SemanticVersion;
import com.joako601.repopulse.shared.CommitType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read API for the changes not released yet. Asks GitHub for the current tags and commits.
 */
@RestController
@RequestMapping("/api/v1/repositories/{owner}/{repo}/changelog")
@Tag(name = "Changelog")
@SecurityRequirement(name = "apiKey")
@ApiResponse(responseCode = "200", description = "OK")
@ApiResponse(responseCode = "401", description = "Missing or invalid API key")
@ApiResponse(responseCode = "404", description = "The App has no access to the repository")
@ApiResponse(responseCode = "502", description = "GitHub could not answer, or the App lacks the Contents permission")
@ApiResponse(responseCode = "503", description = "GitHub rate limit reached; see Retry-After")
class ChangelogController {

    private final ChangelogService changelogs;

    ChangelogController(ChangelogService changelogs) {
        this.changelogs = changelogs;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Changes merged since the last version, and the version they make",
            description = "Also available as Markdown with Accept: text/markdown.")
    ChangelogResponse json(@PathVariable String owner, @PathVariable String repo) {
        return ChangelogResponse.of(changelogs.unreleased(owner, repo));
    }

    @GetMapping(produces = MediaType.TEXT_MARKDOWN_VALUE)
    @Operation(summary = "Changes merged since the last version, and the version they make")
    String markdown(@PathVariable String owner, @PathVariable String repo) {
        return ReleaseNotes.markdown(changelogs.unreleased(owner, repo).changelog()) + "\n";
    }

    @Schema(name = "Changelog")
    record ChangelogResponse(
            String repository,
            @Schema(description = "Null if the repository has no version tags") String previousVersion,
            @Schema(description = "Null if there is nothing to release") String nextVersion,
            @Schema(description = "Whether the import of past pull requests has finished") boolean historyComplete,
            @Schema(description = "Commits of the main branch without a known pull request. Null without a previous "
                    + "version") Integer unlinkedCommits,
            List<SectionResponse> sections) {

        static ChangelogResponse of(Unreleased unreleased) {
            Changelog changelog = unreleased.changelog();
            return new ChangelogResponse(unreleased.repository().fullName(),
                    changelog.previous() == null ? null : changelog.previous().toString(),
                    changelog.nextVersion().map(SemanticVersion::toString).orElse(null),
                    unreleased.historyComplete(), changelog.unlinkedCommits(),
                    changelog.sections().entrySet().stream()
                            .map(entry -> new SectionResponse(entry.getKey().title(),
                                    entry.getValue().stream().map(ChangeResponse::of).toList()))
                            .toList());
        }
    }

    @Schema(name = "ChangelogSection")
    record SectionResponse(String title, List<ChangeResponse> changes) {
    }

    @Schema(name = "Change")
    record ChangeResponse(@Schema(description = "Pull request number") int number,
            @Schema(description = "Null if the title does not follow Conventional Commits") CommitType type,
            String scope, String description, boolean breaking) {

        static ChangeResponse of(Change change) {
            return new ChangeResponse(change.number(), change.type(), change.scope(), change.description(), change.breaking());
        }
    }
}
