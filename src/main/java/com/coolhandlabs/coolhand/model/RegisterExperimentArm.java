package com.coolhandlabs.coolhand.model;

/**
 * One arm of {@link RegisterExperimentParams}. An arm with a {@code templateId} or
 * {@code templateExternalKey} is scored on that template's traffic; one with neither on the logs
 * tagged with it (see {@link ExperimentArm#declared()}).
 *
 * @param key the arm's key, unique within the experiment (required)
 * @param role {@code champion} or {@code challenger} (required; exactly one champion)
 * @param name display name
 * @param templateId template hashid
 * @param templateExternalKey template key
 */
public record RegisterExperimentArm(String key, String role, String name, String templateId,
        String templateExternalKey) {

    public static RegisterExperimentArm champion(String key) {
        return new RegisterExperimentArm(key, "champion", null, null, null);
    }

    public static RegisterExperimentArm challenger(String key) {
        return new RegisterExperimentArm(key, "challenger", null, null, null);
    }

    public RegisterExperimentArm withName(String name) {
        return new RegisterExperimentArm(key, role, name, templateId, templateExternalKey);
    }

    public RegisterExperimentArm withTemplateId(String templateId) {
        return new RegisterExperimentArm(key, role, name, templateId, templateExternalKey);
    }

    public RegisterExperimentArm withTemplateExternalKey(String templateExternalKey) {
        return new RegisterExperimentArm(key, role, name, templateId, templateExternalKey);
    }
}
