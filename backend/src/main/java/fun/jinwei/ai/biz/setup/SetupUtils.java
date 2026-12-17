package fun.jinwei.ai.biz.setup;

import java.util.regex.Pattern;

/**
 * 安装向导内部工具。
 */
final class SetupUtils {

    private static final Pattern PASSWORD_PARAM = Pattern.compile("(?i)(password|pwd)\\s*=\\s*[^&;\\s]+");
    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private SetupUtils() {
    }

    /** 通过接口地址查询参数或异常文案中可能携带口令时做脱敏 */
    static String sanitize(String message) {
        if (message == null) {
            return "";
        }
        String cleaned = PASSWORD_PARAM.matcher(message).replaceAll("$1=***");
        cleaned = cleaned.replaceAll("\\s+", " ").trim();
        return cleaned.length() > 400 ? cleaned.substring(0, 400) + "…" : cleaned;
    }

    static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        String message = null;
        int guard = 0;
        while (current != null && guard++ < 12) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                message = current.getMessage();
            }
            current = current.getCause();
        }
        return sanitize(message != null ? message : throwable.getClass().getSimpleName());
    }

    static String quoteIdentifier(String identifier) {
        if (identifier == null || !SAFE_IDENTIFIER.matcher(identifier).matches()) {
            throw new IllegalArgumentException("非法的数据库标识符: " + identifier);
        }
        return "\"" + identifier + "\"";
    }
}
