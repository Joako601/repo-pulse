package com.joako601.repopulse.github.application;

import java.util.Set;

/**
 * Port to ask GitHub which repositories an installation can access right now.
 */
public interface InstallationRepositories {

    /** Ids of every accessible repository; fails rather than returning only some of them. */
    Set<Long> accessibleTo(long installationId);
}
