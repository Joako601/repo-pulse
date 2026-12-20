package com.joako601.repopulse.changelog.application;

/**
 * The repository does not exist or the App has no access to it; callers cannot tell which.
 */
public class RepositoryNotFoundException extends RuntimeException {

    public RepositoryNotFoundException(String owner, String name) {
        super("Repository " + owner + "/" + name + " is not available");
    }
}
