/**
 * Changelog: turns the pull requests merged since the last version into release notes and the next
 * version number, and keeps a draft release on GitHub up to date with them.
 */
@ApplicationModule(displayName = "Changelog", allowedDependencies = { "shared", "github" })
package com.joako601.repopulse.changelog;

import org.springframework.modulith.ApplicationModule;
