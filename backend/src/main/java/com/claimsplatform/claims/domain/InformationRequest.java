package com.claimsplatform.claims.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * An outstanding question put to the claimant.
 *
 * <p>Modelled explicitly rather than left as a note on the claim, because "whose turn
 * is it" is the single most useful thing an officer's queue can tell them. With this
 * entity, a claim waiting on the claimant is a query; without it, it is a convention
 * someone has to remember.
 */
@Entity
@Table(name = "information_request")
public class InformationRequest {

    @Id
    private UUID id;

    @Column(name = "prompt", nullable = false)
    private String prompt;

    @Column(name = "requested_by_officer_id", nullable = false, length = 64)
    private String requestedByOfficerId;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "due_at")
    private Instant dueAt;

    @Column(name = "response")
    private String response;

    @Column(name = "responded_at")
    private Instant respondedAt;

    protected InformationRequest() {
        // for JPA
    }

    InformationRequest(String prompt, String requestedByOfficerId, Instant requestedAt, Instant dueAt) {
        this.id = UUID.randomUUID();
        this.prompt = prompt;
        this.requestedByOfficerId = requestedByOfficerId;
        this.requestedAt = requestedAt;
        this.dueAt = dueAt;
    }

    void fulfil(String response, Instant at) {
        if (!isOpen()) {
            throw new ClaimRuleViolationException("this information request has already been answered");
        }
        this.response = response;
        this.respondedAt = at;
    }

    public boolean isOpen() {
        return respondedAt == null;
    }

    /** True when the claimant has missed the date we asked them to respond by. */
    public boolean isOverdue(Instant now) {
        return isOpen() && dueAt != null && now.isAfter(dueAt);
    }

    public UUID id() {
        return id;
    }

    public String prompt() {
        return prompt;
    }

    public String requestedByOfficerId() {
        return requestedByOfficerId;
    }

    public Instant requestedAt() {
        return requestedAt;
    }

    public Instant dueAt() {
        return dueAt;
    }

    public String response() {
        return response;
    }

    public Instant respondedAt() {
        return respondedAt;
    }
}
