package fun.jinwei.ai.biz.service.embed;

import fun.jinwei.ai.biz.exception.BizException;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 嵌入来源白名单解析与匹配。
 *
 * <p>支持的域名规则（逗号 / 分号 / 换行分隔）：</p>
 * <ul>
 *   <li>{@code *}：不限制来源</li>
 *   <li>{@code app.example.com}：任意协议、任意端口</li>
 *   <li>{@code https://app.example.com}：仅 https 默认端口</li>
 *   <li>{@code http://localhost:3000}：仅指定的协议与端口</li>
 *   <li>{@code *.example.com}：example.com 及其子域名，任意协议与端口</li>
 * </ul>
 *
 * <p>说明：浏览器发送的 {@code Origin} 是唯一可信输入，服务端还会通过
 * {@code Content-Security-Policy: frame-ancestors} 让浏览器强制执行同一份白名单。
 * 非浏览器客户端可以伪造 Origin，因此白名单只是降低令牌被复用的风险，
 * 真正的访问凭证仍然是分享令牌本身。</p>
 */
public final class EmbedOriginPolicy {

    public static final int MAX_RULES = 20;
    public static final int MAX_LENGTH = 2000;

    private EmbedOriginPolicy() {
    }

    /** 判断访问来源是否被允许；白名单为空表示不限制 */
    public static boolean isAllowed(String allowedOrigins, String origin) {
        List<Rule> rules = parseRules(allowedOrigins);
        if (rules.isEmpty()) {
            return true;
        }
        Origin parsed = parseOrigin(origin);
        if (parsed == null) {
            return false;
        }
        for (Rule rule : rules) {
            if (rule.anyHost()) {
                return true;
            }
            if (matches(rule, parsed)) {
                return true;
            }
        }
        return false;
    }

    /** 生成 CSP frame-ancestors 指令；页面只允许被白名单站点 iframe 嵌入 */
    public static String frameAncestors(String allowedOrigins) {
        List<Rule> rules = parseRules(allowedOrigins);
        if (rules.isEmpty() || rules.stream().anyMatch(Rule::anyHost)) {
            return "frame-ancestors *";
        }
        LinkedHashSet<String> sources = new LinkedHashSet<>();
        sources.add("'self'");
        for (Rule rule : rules) {
            String host = (rule.wildcardHost() ? "*." : "") + rule.host();
            String hostWithPort = host + (rule.port() != null ? ":" + rule.port() : "");
            if (rule.scheme() != null) {
                sources.add(rule.scheme() + "://" + hostWithPort);
            } else {
                // 未指定协议时同时放行 http / https
                sources.add("https://" + hostWithPort);
                sources.add("http://" + hostWithPort);
            }
        }
        return "frame-ancestors " + String.join(" ", sources);
    }

    /** 校验并规范化后台提交的域名白名单，非法规则直接拒绝 */
    public static String normalizeInput(String raw) {
        if (raw == null) {
            return null;
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String part : raw.split("[,\\n;]")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }
            value = value.toLowerCase(Locale.ROOT);
            if ("*".equals(value)) {
                return "*";
            }
            if (!isValidRule(value)) {
                throw new BizException(400, "无效的嵌入域名: " + part.trim());
            }
            normalized.add(value);
        }
        if (normalized.size() > MAX_RULES) {
            throw new BizException(400, "最多允许配置 " + MAX_RULES + " 个嵌入域名");
        }
        String joined = String.join(",", normalized);
        if (joined.length() > MAX_LENGTH) {
            throw new BizException(400, "嵌入域名配置过长");
        }
        return joined.isEmpty() ? null : joined;
    }

    /** 单条规则是否合法（用于保存前校验） */
    public static boolean isValidRule(String value) {
        return value != null && parseRule(value) != null;
    }

    private static boolean matches(Rule rule, Origin origin) {
        if (rule.scheme() != null) {
            if (!rule.scheme().equals(origin.scheme())) {
                return false;
            }
            int expectedPort = rule.port() != null ? rule.port() : defaultPort(rule.scheme());
            if (expectedPort != origin.port()) {
                return false;
            }
        } else if (rule.port() != null && rule.port() != origin.port()) {
            // 未指定协议但指定了端口：端口仍需精确匹配
            return false;
        }
        if (rule.wildcardHost()) {
            return origin.host().equals(rule.host()) || origin.host().endsWith("." + rule.host());
        }
        return origin.host().equals(rule.host());
    }

    private static List<Rule> parseRules(String allowedOrigins) {
        if (allowedOrigins == null || allowedOrigins.isBlank()) {
            return List.of();
        }
        List<Rule> rules = new ArrayList<>();
        for (String part : allowedOrigins.split("[,\\n;]")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }
            Rule rule = parseRule(value);
            if (rule != null) {
                rules.add(rule);
            }
        }
        return rules;
    }

    private static Rule parseRule(String value) {
        String raw = value.trim().toLowerCase(Locale.ROOT);
        if (raw.isEmpty()) {
            return null;
        }
        if ("*".equals(raw)) {
            return new Rule(null, "", null, true, false);
        }
        if (raw.endsWith("/")) {
            raw = raw.substring(0, raw.length() - 1);
        }

        String scheme = null;
        if (raw.startsWith("http://")) {
            scheme = "http";
            raw = raw.substring("http://".length());
        } else if (raw.startsWith("https://")) {
            scheme = "https";
            raw = raw.substring("https://".length());
        } else if (raw.contains("://")) {
            return null;
        }
        if (raw.isEmpty() || raw.contains("/") || raw.contains("?") || raw.contains("#") || raw.contains(" ")) {
            return null;
        }

        String host = raw;
        Integer port = null;
        int colon = raw.lastIndexOf(':');
        if (colon > 0 && raw.indexOf(':') == colon) {
            host = raw.substring(0, colon);
            String portText = raw.substring(colon + 1);
            if (!portText.matches("\\d{1,5}")) {
                return null;
            }
            int parsedPort = Integer.parseInt(portText);
            if (parsedPort < 1 || parsedPort > 65535) {
                return null;
            }
            port = parsedPort;
        }

        boolean wildcardHost = host.startsWith("*.");
        if (wildcardHost) {
            host = host.substring(2);
        }
        if (!isValidHost(host)) {
            return null;
        }
        return new Rule(scheme, host, port, false, wildcardHost);
    }

    private static Origin parseOrigin(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return null;
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (host.startsWith("[") && host.endsWith("]")) {
                host = host.substring(1, host.length() - 1);
            }
            String path = uri.getRawPath();
            if (path != null && !path.isEmpty() && !"/".equals(path)) {
                return null;
            }
            int port = uri.getPort();
            if (port == -1) {
                port = defaultPort(scheme);
            }
            if (port < 1 || port > 65535) {
                return null;
            }
            return new Origin(scheme, host, port);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isValidHost(String host) {
        if (host == null || host.isEmpty() || host.length() > 253) {
            return false;
        }
        for (String label : host.split("\\.", -1)) {
            if (label.isEmpty() || label.length() > 63) {
                return false;
            }
            if (!label.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?")) {
                return false;
            }
        }
        return true;
    }

    private static int defaultPort(String scheme) {
        return "http".equals(scheme) ? 80 : 443;
    }

    private record Rule(String scheme, String host, Integer port, boolean anyHost, boolean wildcardHost) {
    }

    private record Origin(String scheme, String host, int port) {
    }
}
