package org.fossify.messages.daily;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import javax.net.ssl.SSLException;

/**
 * HTTPS client for the two official providers. No automatic retries or redirects: each call either
 * records one response's usage or one failed attempt. Only text is requested; no tools are offered.
 */
final class ModelGateway {
    interface UsageSink {
        UsageLedger.Record success(ModelCatalog.Provider provider, String model,
                                   UsageLedger.Usage usage, long atMillis);
        void failure(ModelCatalog.Provider provider, String model, long atMillis);
    }

    interface Transport {
        HttpResult send(String method, String url, String bearer, String body,
                        int connectTimeoutMs, int readTimeoutMs) throws IOException;
    }

    static final class HttpResult {
        final int status;
        final String body;

        HttpResult(int status, String body) {
            this.status = status;
            this.body = body == null ? "" : body;
        }
    }

    static final class Completion {
        final boolean ok;
        final String text;
        final String finishReason;
        final String error;
        final UsageLedger.Usage usage;
        final boolean truncated;
        final UsageLedger.Record record;

        Completion(boolean ok, String text, String finishReason, String error,
                   UsageLedger.Usage usage, boolean truncated) {
            this(ok, text, finishReason, error, usage, truncated, null);
        }

        Completion(boolean ok, String text, String finishReason, String error,
                   UsageLedger.Usage usage, boolean truncated, UsageLedger.Record record) {
            this.ok = ok;
            this.text = text;
            this.finishReason = finishReason;
            this.error = error;
            this.usage = usage;
            this.truncated = truncated;
            this.record = record;
        }
    }

    static final class TestResult {
        final boolean ok;
        final String message;

        TestResult(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    private static final class Parsed {
        String text;
        String finishReason;
        UsageLedger.Usage usage;
        boolean truncated;
    }

    private static final int MAX_RESPONSE_BYTES = 2_000_000;
    private final Transport transport;

    ModelGateway() {
        transport = new UrlConnectionTransport();
    }

    ModelGateway(Transport transport) {
        this.transport = transport;
    }

    /** The exact URL posted by both the preview and the request; same normalization and path. */
    static String endpointUrl(ModelCatalog.Provider provider, String baseUrl) {
        String suffix = provider.protocol == ModelCatalog.Protocol.CHAT_COMPLETIONS
                ? "/chat/completions" : "/responses";
        return Endpoint.join(baseUrl, suffix);
    }

    Completion complete(ModelCatalog.Provider provider, String baseUrl, String model, String key,
                        String system, String user, UsageSink sink, LongSupplier clock) {
        if (provider == null || ModelCatalog.model(provider, model) == null)
            return preflight("当前模型不在官方已核验列表，请重新选择模型。");
        if (key == null || key.isEmpty()) return preflight("请先设置 API Key。");
        final String url;
        final String body;
        try {
            url = endpointUrl(provider, baseUrl);
            body = requestBody(provider, model, system, user);
        } catch (IllegalArgumentException bad) {
            return preflight("API 地址或请求参数无效，请检查模型设置。");
        }
        final HttpResult response;
        try {
            response = transport.send("POST", url, key, body, 15000, 30000);
        } catch (SocketTimeoutException timeout) {
            sink.failure(provider, model, clock.getAsLong());
            return error("请求超时，未取得响应；未自动重试。若服务商已处理，实际账单仍可能产生费用。");
        } catch (UnknownHostException host) {
            sink.failure(provider, model, clock.getAsLong());
            return error("无法解析服务地址，请检查网络与 HTTPS 地址。");
        } catch (SSLException tls) {
            sink.failure(provider, model, clock.getAsLong());
            return error("安全连接失败，请检查 HTTPS 地址、证书与系统时间。");
        } catch (IOException network) {
            sink.failure(provider, model, clock.getAsLong());
            return error("网络连接失败或响应过大，未取得结果；未自动重试。");
        } catch (RuntimeException bad) {
            sink.failure(provider, model, clock.getAsLong());
            return error("网络请求失败，未取得结果；未自动重试。");
        }
        long at = clock.getAsLong();
        if (response == null) {
            sink.failure(provider, model, at);
            return error("未收到服务响应，请稍后重试。");
        }
        if (response.status < 200 || response.status >= 300) {
            sink.failure(provider, model, at);
            return error(httpError(response.status));
        }
        Parsed parsed;
        try {
            parsed = parse(provider, response.body);
        } catch (RuntimeException bad) {
            // A 2xx envelope we cannot parse is not a usable response (and no usage can be trusted).
            sink.failure(provider, model, at);
            return error("服务返回了无法识别的响应格式；本次用量未计入，实际账单以服务商为准。");
        }
        UsageLedger.Record record = sink.success(provider, model, parsed.usage, at);
        if (parsed.text == null || parsed.text.trim().isEmpty()) {
            return new Completion(false, null, parsed.finishReason,
                    "模型未返回可显示的文本，未自动重试。", parsed.usage, parsed.truncated, record);
        }
        return new Completion(true, parsed.text.trim(), parsed.finishReason, null, parsed.usage,
                parsed.truncated, record);
    }

    TestResult testConnection(ModelCatalog.Provider provider, String baseUrl, String model, String key) {
        if (provider == null || ModelCatalog.model(provider, model) == null)
            return new TestResult(false, "当前模型未通过官方已核验列表，请重新选择模型。");
        if (key == null || key.isEmpty()) return new TestResult(false, "请先填写 API Key，再测试连接。");
        final String url;
        try {
            Endpoint.normalize(baseUrl);
            url = Endpoint.join(baseUrl, "/models");
        } catch (IllegalArgumentException bad) {
            return new TestResult(false, "API 地址无效，请填写 HTTPS 基地址。");
        }
        final HttpResult response;
        try {
            // GET /models: no messages, no SMS content and no model token generation.
            response = transport.send("GET", url, key, null, 10000, 15000);
        } catch (SocketTimeoutException timeout) {
            return new TestResult(false, "连接超时，请检查网络后重试。");
        } catch (UnknownHostException host) {
            return new TestResult(false, "无法解析服务地址，请检查 HTTPS 地址与网络。");
        } catch (SSLException tls) {
            return new TestResult(false, "安全连接失败，请检查证书、地址或系统时间。");
        } catch (IOException network) {
            return new TestResult(false, "网络连接失败，请检查网络后重试。");
        } catch (RuntimeException bad) {
            return new TestResult(false, "连接测试失败，请稍后重试。");
        }
        if (response == null) return new TestResult(false, "未收到服务响应，请稍后重试。");
        if (response.status < 200 || response.status >= 300)
            return new TestResult(false, httpError(response.status));
        try {
            Map<String, Object> root = AssistantJson.map(AssistantJson.parse(response.body));
            List<Object> data = root == null ? null : AssistantJson.list(root.get("data"));
            if (data == null) return new TestResult(false, "服务返回的模型列表格式异常。");
            boolean found = false;
            for (Object item : data) {
                Map<String, Object> modelRow = AssistantJson.map(item);
                String id = modelRow == null ? null : AssistantJson.string(modelRow.get("id"));
                if (model.equals(id)) {
                    found = true;
                    break;
                }
            }
            if (!found) return new TestResult(false, "连接成功，但当前模型不在此账户的可用列表中，请重新选择。");
            return new TestResult(true, "连接成功：当前模型可用（仅查询模型列表，未发送短信或生成内容）。");
        } catch (RuntimeException bad) {
            return new TestResult(false, "服务返回的模型列表格式异常。");
        }
    }

    static String requestBody(ModelCatalog.Provider provider, String model, String system, String user) {
        if (provider.protocol == ModelCatalog.Protocol.CHAT_COMPLETIONS) {
            String compact = AssistantJson.quote(model);
            StringBuilder out = new StringBuilder();
            out.append("{\"model\":").append(compact)
                    .append(",\"messages\":[{\"role\":\"system\",\"content\":")
                    .append(AssistantJson.quote(system))
                    .append("},{\"role\":\"user\",\"content\":")
                    .append(AssistantJson.quote(user))
                    .append("}],\"stream\":false,\"max_tokens\":700");
            if (ModelCatalog.DEEPSEEK.equals(provider.id)) {
                // Current DeepSeek models think by default; this short summary task is explicitly non-thinking.
                out.append(",\"thinking\":{\"type\":\"disabled\"}");
            }
            return out.append('}').toString();
        }
        return "{\"model\":" + AssistantJson.quote(model)
                + ",\"instructions\":" + AssistantJson.quote(system)
                + ",\"input\":" + AssistantJson.quote(user)
                + ",\"max_output_tokens\":1000,\"store\":false}";
    }

    private static Parsed parse(ModelCatalog.Provider provider, String body) {
        Map<String, Object> root = AssistantJson.map(AssistantJson.parse(body));
        if (root == null) throw new IllegalArgumentException("JSON root");
        Parsed parsed = new Parsed();
        if (provider.protocol == ModelCatalog.Protocol.CHAT_COMPLETIONS) {
            parsed.usage = chatUsage(AssistantJson.map(root.get("usage")));
            List<Object> choices = AssistantJson.list(root.get("choices"));
            if (choices != null && !choices.isEmpty()) {
                Map<String, Object> choice = AssistantJson.map(choices.get(0));
                if (choice != null) {
                    Map<String, Object> message = AssistantJson.map(choice.get("message"));
                    if (message != null) parsed.text = AssistantJson.string(message.get("content"));
                    parsed.finishReason = AssistantJson.string(choice.get("finish_reason"));
                    parsed.truncated = "length".equals(parsed.finishReason);
                }
            }
        } else {
            parsed.usage = responsesUsage(AssistantJson.map(root.get("usage")));
            String topLevel = AssistantJson.string(root.get("output_text"));
            StringBuilder text = new StringBuilder();
            List<Object> output = AssistantJson.list(root.get("output"));
            if (output != null) {
                for (Object item : output) {
                    Map<String, Object> entry = AssistantJson.map(item);
                    if (entry == null) continue;
                    if (!"message".equals(AssistantJson.string(entry.get("type")))) continue;
                    List<Object> content = AssistantJson.list(entry.get("content"));
                    if (content == null) continue;
                    for (Object part : content) {
                        Map<String, Object> atom = AssistantJson.map(part);
                        if (atom == null) continue;
                        String type = AssistantJson.string(atom.get("type"));
                        if (!"output_text".equals(type) && !"text".equals(type)) continue;
                        String value = AssistantJson.string(atom.get("text"));
                        if (value != null) text.append(value);
                    }
                }
            }
            if (text.length() == 0 && topLevel != null) text.append(topLevel);
            if (text.length() > 0) parsed.text = text.toString();
            Map<String, Object> incomplete = AssistantJson.map(root.get("incomplete_details"));
            parsed.finishReason = incomplete == null ? AssistantJson.string(root.get("status"))
                    : AssistantJson.string(incomplete.get("reason"));
            parsed.truncated = "incomplete".equals(AssistantJson.string(root.get("status")))
                    || "length".equals(parsed.finishReason) || "max_output_tokens".equals(parsed.finishReason);
        }
        return parsed;
    }

    private static UsageLedger.Usage chatUsage(Map<String, Object> usage) {
        if (usage == null) return null;
        Long input = AssistantJson.nonNegativeLong(usage.get("prompt_tokens"));
        Long output = AssistantJson.nonNegativeLong(usage.get("completion_tokens"));
        if (input == null || output == null) return null;
        Long cached = AssistantJson.nonNegativeLong(usage.get("prompt_cache_hit_tokens"));
        Map<String, Object> promptDetails = AssistantJson.map(usage.get("prompt_tokens_details"));
        if (cached == null && promptDetails != null)
            cached = AssistantJson.nonNegativeLong(promptDetails.get("cached_tokens"));
        return new UsageLedger.Usage(input, output, cached == null ? 0 : Math.min(cached, input));
    }

    private static UsageLedger.Usage responsesUsage(Map<String, Object> usage) {
        if (usage == null) return null;
        Long input = AssistantJson.nonNegativeLong(usage.get("input_tokens"));
        Long output = AssistantJson.nonNegativeLong(usage.get("output_tokens"));
        if (input == null || output == null) return null;
        Long cached = null;
        Map<String, Object> details = AssistantJson.map(usage.get("input_tokens_details"));
        if (details != null) cached = AssistantJson.nonNegativeLong(details.get("cached_tokens"));
        return new UsageLedger.Usage(input, output, cached == null ? 0 : Math.min(cached, input));
    }

    static String httpError(int status) {
        if (status == 400) return "请求被拒绝（HTTP 400），请检查模型与接口设置。";
        if (status == 401) return "认证失败（HTTP 401），请检查 API Key。";
        if (status == 402) return "账户余额不足（HTTP 402）。";
        if (status == 403) return "无权访问（HTTP 403），请检查密钥权限。";
        if (status == 404) return "接口或模型不存在（HTTP 404），请检查 HTTPS 地址与模型。";
        if (status == 408) return "服务端请求超时（HTTP 408），请稍后重试。";
        if (status == 413) return "请求内容过大（HTTP 413），请减少输入。";
        if (status == 422) return "请求参数未被接受（HTTP 422），请检查模型设置。";
        if (status == 429) return "请求过于频繁或额度受限（HTTP 429），请稍后重试。";
        if (status >= 500) return "服务暂时不可用（HTTP " + status + "），请稍后重试。";
        if (status >= 300 && status < 400) return "地址返回重定向，为保护密钥未自动跟随，请填写最终 HTTPS 基地址。";
        return "请求失败（HTTP " + status + "）。";
    }

    private static Completion preflight(String message) {
        return new Completion(false, null, null, message, null, false);
    }

    private static Completion error(String message) {
        return new Completion(false, null, null, message, null, false);
    }

    /** Disables redirects and caches, restricts transport to HTTPS, and never logs headers or bodies. */
    static final class UrlConnectionTransport implements Transport {
        @Override public HttpResult send(String method, String url, String bearer, String body,
                                         int connectTimeoutMs, int readTimeoutMs) throws IOException {
            URL address = new URL(url);
            if (!"https".equalsIgnoreCase(address.getProtocol())) throw new IOException("HTTPS required");
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) address.openConnection();
                connection.setRequestMethod(method);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(connectTimeoutMs);
                connection.setReadTimeout(readTimeoutMs);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "SMSAssistant/0.4");
                if (bearer != null) connection.setRequestProperty("Authorization", "Bearer " + bearer);
                if (body != null) {
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    connection.setFixedLengthStreamingMode(bytes.length);
                    try (OutputStream stream = connection.getOutputStream()) {
                        stream.write(bytes);
                    }
                }
                int status = connection.getResponseCode();
                InputStream stream = status >= 200 && status < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                String response = "";
                if (stream != null) {
                    try (InputStream input = stream) {
                        ByteArrayOutputStream output = new ByteArrayOutputStream();
                        byte[] buffer = new byte[8192];
                        int total = 0;
                        int read;
                        while ((read = input.read(buffer)) != -1) {
                            total += read;
                            if (total > MAX_RESPONSE_BYTES) throw new IOException("Response too large");
                            output.write(buffer, 0, read);
                        }
                        response = new String(output.toByteArray(), StandardCharsets.UTF_8);
                    }
                }
                return new HttpResult(status, response);
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
    }
}
