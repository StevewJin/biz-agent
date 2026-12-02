package fun.jinwei.ai.biz.dto.response;

/**
 * 智能体嵌入配置（后台视角）。
 *
 * @param configured 是否已保存过嵌入配置
 */
public record AgentEmbedResponse(
        boolean enabled,
        String title,
        String welcomeMessage,
        String icon,
        String themeColor,
        String position,
        String allowedOrigins,
        boolean showBranding,
        boolean configured,
        String shareToken
) {
}
