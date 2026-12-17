/**
 * Labeling: applies type labels (Conventional Commits) and size labels to pull requests, reacting
 * to pull request events and writing to GitHub through the github module's public API.
 */
@ApplicationModule(displayName = "Labeling", allowedDependencies = { "shared", "ingestion :: events", "github" })
package com.joako601.repopulse.labeling;

import org.springframework.modulith.ApplicationModule;
