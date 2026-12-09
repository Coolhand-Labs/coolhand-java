package com.coolhandlabs.coolhand.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

/**
 * One arm's score on one metric: an {@link ExperimentRateScore} on a rate metric, an
 * {@link ExperimentAverageScore} on an average one.
 */
public sealed interface ExperimentArmScore permits ExperimentRateScore, ExperimentAverageScore {
    /** @return requests (or votes, or evals) the arm was scored on */
    long n();

    /** @return the arm's rate or mean; {@code null} when {@code n} is 0 */
    Double value();

    /** @return {@code value} minus the champion's; {@code null} for the champion */
    Double delta();

    /** @return z-score against the champion; {@code null} for the champion or untested */
    Double z();

    /** @return the highest confidence level {@code z} reaches ({@code 0.9}, {@code 0.95}, {@code 0.99}), or {@code null} */
    Double confidence();

    /** @return simulated probability this arm is the best; {@code null} until every arm has data */
    Double pWinner();

    /**
     * @return why the difference wasn't tested ({@code needs_participants}, {@code needs_conversions} or
     *     {@code no_variance}), or {@code null}
     */
    String note();

    /** @return fields the API definition does not declare, as the server sent them */
    Map<String, JsonNode> additionalProperties();
}
