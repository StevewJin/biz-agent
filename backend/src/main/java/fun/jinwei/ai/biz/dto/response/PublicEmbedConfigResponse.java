package fun.jinwei.ai.biz.dto.response;

/**
 * 公开嵌入引导配置（访客视角），只包含展示所需字段。
 *
 * @param message 未开启嵌入时的提示文案
 */
public record PublicEmbedConfigResponse(
        boolean enabled,
        String message,
        String agentName,
        String logo,
        String description,
        String title,
        String welcomeMessage,
        String icon,
        String themeColor,
        String position,
        boolean showBranding,
        int maxAnonymousMessages,
        int maxAnonymousConversations
) {
}
