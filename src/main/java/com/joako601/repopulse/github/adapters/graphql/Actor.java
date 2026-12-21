package com.joako601.repopulse.github.adapters.graphql;

/** Author of something, as GraphQL describes it. Null in the response if the account was deleted. */
record Actor(String __typename, String login) {

    private static final String BOT_SUFFIX = "[bot]";

    /** GraphQL drops the {@code [bot]} suffix that webhooks and REST include; restore it to match them. */
    static String login(Actor actor) {
        if (actor == null) {
            return null;
        }
        return isBot(actor) && !actor.login().endsWith(BOT_SUFFIX) ? actor.login() + BOT_SUFFIX : actor.login();
    }

    static boolean isBot(Actor actor) {
        return actor != null && "Bot".equals(actor.__typename());
    }
}
