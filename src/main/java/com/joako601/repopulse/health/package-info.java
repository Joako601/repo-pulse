/**
 * Health: rates how a repository is doing from its pull requests, issues, releases, CI and dependencies.
 * It stores nothing: every answer is calculated when it is requested.
 */
@ApplicationModule(displayName = "Health", allowedDependencies = { "shared", "github", "metrics", "changelog" })
package com.joako601.repopulse.health;

import org.springframework.modulith.ApplicationModule;
