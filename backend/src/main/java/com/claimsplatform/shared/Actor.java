package com.claimsplatform.shared;

/**
 * Who performed an action. Every state change on a claim records one, because an
 * insurer's claim history is only useful if it answers "who decided this".
 *
 * <p>Identity is stubbed in this build (supplied by a request header rather than a
 * verified token), but the domain is written as though it were real, so swapping in
 * authentication does not change any of this code.
 */
public record Actor(String id, ActorType type) {

    public Actor {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("actor id is required");
        }
        if (type == null) {
            throw new IllegalArgumentException("actor type is required");
        }
    }

    public static Actor claimant(String id) {
        return new Actor(id, ActorType.CLAIMANT);
    }

    public static Actor officer(String id) {
        return new Actor(id, ActorType.OFFICER);
    }

    public static Actor manager(String id) {
        return new Actor(id, ActorType.MANAGER);
    }

    public static Actor system() {
        return new Actor("system", ActorType.SYSTEM);
    }
}
