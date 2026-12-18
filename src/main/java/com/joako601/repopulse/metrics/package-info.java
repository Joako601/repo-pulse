/**
 * Metrics: how pull requests flow through a repository, calculated on request from the catalog of the
 * github module. Owns no data. Deliberately measures repositories, not people.
 */
@ApplicationModule(displayName = "Metrics", allowedDependencies = { "shared", "github" })
package com.joako601.repopulse.metrics;

import org.springframework.modulith.ApplicationModule;
