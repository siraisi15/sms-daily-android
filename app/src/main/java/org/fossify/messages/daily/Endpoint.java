package org.fossify.messages.daily;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** Enforces the user's "HTTPS address" setting before any key is read or sent. */
final class Endpoint {
    private Endpoint() {}

    static String normalize(String raw) {
        if (raw == null) throw new IllegalArgumentException("请输入 HTTPS 地址");
        String value = raw.trim();
        if (value.isEmpty() || value.length() > 512) throw new IllegalArgumentException("地址长度无效");
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i)) || Character.isISOControl(value.charAt(i))) {
                throw new IllegalArgumentException("地址不能包含空白或控制字符");
            }
        }
        final URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException bad) {
            throw new IllegalArgumentException("地址格式无效");
        }
        if (!uri.isAbsolute() || uri.isOpaque() || !"https".equalsIgnoreCase(uri.getScheme()))
            throw new IllegalArgumentException("仅支持 HTTPS 地址");
        if (uri.getRawUserInfo() != null) throw new IllegalArgumentException("地址不能包含用户名或密码");
        if (uri.getRawQuery() != null || uri.getRawFragment() != null)
            throw new IllegalArgumentException("地址不能包含查询参数或片段");
        String host = uri.getHost();
        if (host == null || host.isEmpty()) throw new IllegalArgumentException("地址缺少有效主机名");
        if (uri.getPort() == 0 || uri.getPort() > 65535) throw new IllegalArgumentException("端口无效");
        String path = uri.getRawPath();
        if (path == null) path = "";
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        if (!path.isEmpty() && !path.startsWith("/")) throw new IllegalArgumentException("地址路径无效");
        for (String part : path.split("/")) if ("..".equals(part) || ".".equals(part))
            throw new IllegalArgumentException("地址路径不能包含相对路径");
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith("/chat/completions") || lower.endsWith("/responses") || lower.endsWith("/models"))
            throw new IllegalArgumentException("请填写 API 基地址，不要附加具体接口路径");
        try {
            return new URI("https", null, host, uri.getPort(), path.isEmpty() ? null : path, null, null)
                    .toASCIIString();
        } catch (URISyntaxException bad) {
            throw new IllegalArgumentException("地址格式无效");
        }
    }

    static String join(String normalizedBase, String suffix) {
        String base = normalize(normalizedBase);
        if (suffix == null || !suffix.startsWith("/")) throw new IllegalArgumentException("接口路径无效");
        String address = base + suffix;
        try {
            URI result = new URI(address);
            if (!"https".equalsIgnoreCase(result.getScheme())) throw new IllegalArgumentException("仅支持 HTTPS 地址");
            return result.toASCIIString();
        } catch (URISyntaxException bad) {
            throw new IllegalArgumentException("地址格式无效");
        }
    }

    /** AAD/binding for the stored key: changing provider or address makes the old ciphertext unusable. */
    static String binding(String providerId, String baseUrl) {
        return providerId + "\n" + normalize(baseUrl);
    }
}
