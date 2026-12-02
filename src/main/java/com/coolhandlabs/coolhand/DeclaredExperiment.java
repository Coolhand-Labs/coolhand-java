package com.coolhandlabs.coolhand;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * The experiment arm an LLM call ran under, sent inside {@code llm_request_log.declared.experiment}
 * so Coolhand can score each arm on the calls tagged with it. See {@code docs/experiments.md}.
 *
 * @param key the experiment's key: at most 255 characters, starting with a letter or digit, made of
 *     letters, digits and {@code _.:#/?!-}
 * @param arm the arm's key (e.g. {@code champion}, {@code challenger}): same characters, at most 100
 * @param fingerprint the challenger revision, 1-64 lowercase hex characters; {@code null} for none
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"key", "arm", "fingerprint"})
public record DeclaredExperiment(String key, String arm, String fingerprint) {

    public static DeclaredExperiment of(String key, String arm) {
        return new DeclaredExperiment(key, arm, null);
    }

    public DeclaredExperiment withFingerprint(String fingerprint) {
        return new DeclaredExperiment(key, arm, fingerprint);
    }
}
