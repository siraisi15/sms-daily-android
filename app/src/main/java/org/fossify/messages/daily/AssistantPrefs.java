package org.fossify.messages.daily;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The private "assistant" preferences file. Contains only user settings, usage rates and the prompt.
 * The API key is deliberately never written here: SecretVault owns a separate encrypted file.
 */
final class AssistantPrefs {
    static final String FILE = "assistant";

    private final SharedPreferences prefs;

    AssistantPrefs(Context context) {
        prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    String prompt() {
        return limitedPrompt(rawPrompt());
    }

    /** Full stored value; lets settings show a legacy oversized prompt without rewriting it on open. */
    String rawPrompt() {
        return prefs.getString("prompt", "");
    }

    void setPrompt(String prompt) {
        prefs.edit().putString("prompt", limitedPrompt(prompt)).apply();
    }

    private static String limitedPrompt(String prompt) {
        String value = prompt == null ? "" : prompt;
        return value.length() > SmsSanitizer.MAX_PROMPT_CHARS
                ? value.substring(0, SmsSanitizer.MAX_PROMPT_CHARS) : value;
    }

    boolean maskPhone() {
        return prefs.getBoolean("mask_phone", true);
    }

    boolean filterOtp() {
        return prefs.getBoolean("filter_otp", true);
    }

    boolean previewBeforeSend() {
        return prefs.getBoolean("preview_content_v5", true);
    }

    void setBoolean(String key, boolean value) {
        if (!"mask_phone".equals(key) && !"filter_otp".equals(key) && !"preview_content_v5".equals(key))
            throw new IllegalArgumentException("Unknown privacy option");
        prefs.edit().putBoolean(key, value).apply();
    }

    ModelCatalog.Provider provider() {
        ModelCatalog.Provider stored = ModelCatalog.provider(
                prefs.getString("provider", ModelCatalog.DEFAULT_PROVIDER));
        return stored == null ? ModelCatalog.defaultProvider() : stored;
    }

    String providerId() {
        return provider().id;
    }

    String model() {
        return prefs.getString("model", provider().defaultModel);
    }

    String baseUrl() {
        return prefs.getString("api_url", provider().defaultBaseUrl);
    }

    String[] customRates(String providerId, String modelId) {
        return new String[]{
                prefs.getString(priceKey(providerId, modelId, "hit"), ""),
                prefs.getString(priceKey(providerId, modelId, "miss"), ""),
                prefs.getString(priceKey(providerId, modelId, "output"), "")
        };
    }

    void setCustomRates(String providerId, String modelId, String hit, String miss, String output) {
        prefs.edit()
                .putString(priceKey(providerId, modelId, "hit"), hit == null ? "" : hit)
                .putString(priceKey(providerId, modelId, "miss"), miss == null ? "" : miss)
                .putString(priceKey(providerId, modelId, "output"), output == null ? "" : output)
                .apply();
    }

    private static String priceKey(String providerId, String modelId, String field) {
        return "price." + providerId + "." + modelId + "." + field;
    }

    String budget() {
        return prefs.getString("budget_cny", "");
    }

    void selectProvider(ModelCatalog.Provider next) {
        if (next == null) throw new IllegalArgumentException("Unknown provider");
        if (next.id.equals(provider().id)) return;
        prefs.edit()
                .putString("provider", next.id)
                .putString("model", next.defaultModel)
                .putString("api_url", next.defaultBaseUrl)
                .apply();
    }

    void selectModel(String modelId) {
        if (ModelCatalog.model(provider(), modelId) == null) throw new IllegalArgumentException("Unverified model");
        prefs.edit().putString("model", modelId).apply();
    }

    void setApiUrl(String normalized) {
        Endpoint.normalize(normalized);
        prefs.edit().putString("api_url", normalized).apply();
    }

    void setBudget(String stored) {
        prefs.edit().putString("budget_cny", stored == null ? "" : stored).apply();
    }

    /** Configuration check that never throws, used before a preview or network request. */
    String configurationProblem() {
        ModelCatalog.Provider provider = provider();
        String model = model();
        if (ModelCatalog.model(provider, model) == null)
            return "当前模型不在官方已核验列表（" + ModelCatalog.CHECKED_ON + "），请重新选择模型。";
        try {
            Endpoint.normalize(baseUrl());
        } catch (IllegalArgumentException bad) {
            return "API 地址无效，请填写 HTTPS 基地址。";
        }
        return null;
    }
}
