/**
 * GitHub integration: authenticates as a GitHub App, talks to the REST (and later GraphQL) API with
 * rate-limit and ETag handling, and keeps a local catalog of installations, repositories and pull
 * requests. Its public API is the set of types in this base package.
 */
@ApplicationModule(displayName = "GitHub", allowedDependencies = { "shared", "ingestion :: events" })
package com.joako601.repopulse.github;

import org.springframework.modulith.ApplicationModule;
