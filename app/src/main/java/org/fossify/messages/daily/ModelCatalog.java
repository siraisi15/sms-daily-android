package org.fossify.messages.daily;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Model allow-list checked against the providers' official public documentation on 2026-12-30.
 *
 * Sources:
 *  - https://api-docs.deepseek.com/zh-cn/quick_start/pricing/ and /zh-cn/api/create-chat-completion/
 *    Current model IDs: deepseek-flash, deepseek-v4-pro. The older chat/reasoner aliases are retired.
 *  - https://developers.openai.com/api/docs/models
 *    Featured current model IDs: gpt-6.3-astra, gpt-6.2-sol, gpt-6.1-terra, gpt-6-luna.
 *
 * The catalogue is intentionally small and explicit. A model ID is accepted only if it is listed for
 * its provider here; the connection check additionally verifies it against GET /models for the account.
 */
final class ModelCatalog {
    static final String CHECKED_ON = "2026-12-30";
    static final String DEEPSEEK = "deepseek";
    static final String OPENAI = "openai";
    static final String DEFAULT_PROVIDER = DEEPSEEK;

    enum Protocol {
        /** OpenAI-compatible POST /chat/completions. */
        CHAT_COMPLETIONS,
        /** OpenAI Responses API POST /responses. */
        OPENAI_RESPONSES
    }

    static final class Model {
        final String id;
        final String label;

        Model(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    static final class Provider {
        final String id;
        final String label;
        final String defaultBaseUrl;
        final String defaultModel;
        final Protocol protocol;
        final List<Model> models;
        final String documentation;

        Provider(String id, String label, String defaultBaseUrl, String defaultModel, Protocol protocol,
                 String documentation, Model... models) {
            this.id = id;
            this.label = label;
            this.defaultBaseUrl = defaultBaseUrl;
            this.defaultModel = defaultModel;
            this.protocol = protocol;
            this.models = Collections.unmodifiableList(Arrays.asList(models));
            this.documentation = documentation;
        }

        Model model(String id) {
            for (Model model : models) if (model.id.equals(id)) return model;
            return null;
        }
    }

    private static final List<Provider> PROVIDERS = Collections.unmodifiableList(Arrays.asList(
            new Provider(DEEPSEEK, "DeepSeek", "https://api.deepseek.com", "deepseek-flash",
                    Protocol.CHAT_COMPLETIONS,
                    "https://api-docs.deepseek.com/zh-cn/quick_start/pricing/",
                    new Model("deepseek-flash", "DeepSeek Flash"),
                    new Model("deepseek-v4-pro", "DeepSeek V4 Pro")),
            new Provider(OPENAI, "OpenAI", "https://api.openai.com/v1", "gpt-6-luna",
                    Protocol.OPENAI_RESPONSES,
                    "https://developers.openai.com/api/docs/models",
                    new Model("gpt-6.3-astra", "GPT-6.3 Astra"),
                    new Model("gpt-6.2-sol", "GPT-6.2 Sol"),
                    new Model("gpt-6.1-terra", "GPT-6.1 Terra"),
                    new Model("gpt-6-luna", "GPT-6 Luna")))
    );

    private ModelCatalog() {}

    static List<Provider> providers() {
        return PROVIDERS;
    }

    static Provider provider(String id) {
        for (Provider provider : PROVIDERS) if (provider.id.equals(id)) return provider;
        return null;
    }

    static Provider defaultProvider() {
        return provider(DEFAULT_PROVIDER);
    }

    static Model model(Provider provider, String id) {
        return provider == null ? null : provider.model(id);
    }
}
