package com.claimsplatform.workload;

/**
 * How many open claims sit in each state: the shape of the pipeline, and where it is
 * blocked. A large INFO_REQUESTED figure means the backlog is waiting on claimants
 * rather than on staff, which is a different problem with a different fix.
 */
public record StatusCount(String status, Long openClaims) {
}
