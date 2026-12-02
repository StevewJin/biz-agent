package fun.jinwei.ai.biz.service.embed;

import fun.jinwei.ai.biz.dto.response.AgentEmbedResponse;
import fun.jinwei.ai.biz.dto.response.PublicEmbedConfigResponse;
import fun.jinwei.ai.biz.entity.Agent;
import fun.jinwei.ai.biz.entity.AgentEmbed;
import fun.jinwei.ai.biz.exception.BizException;
import fun.jinwei.ai.biz.repository.AgentEmbedRepository;
import fun.jinwei.ai.biz.service.agent.AgentService;
import fun.jinwei.ai.biz.service.share.ShareLimits;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 智能体网页嵌入配置。
 *
 * <p>嵌入不复制智能体能力，只是把公开分享链接包装成悬浮聊天入口：
 * 页面嵌入 {@code /embed.js} 加载器，点击后 iframe 打开 {@code /embed/{shareToken}}，
 * 对话继续走 {@code /api/agent/public/**} 的匿名访问通道。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentEmbedService {

    public static final String DEFAULT_THEME_COLOR = "#6366F1";
    public static final String DEFAULT_POSITION = "right";

    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    private final AgentEmbedRepository embedRepository;
    private final AgentService agentService;

    /** 后台读取嵌入配置；未保存过时返回按智能体信息推导的默认值 */
    @Transactional(readOnly = true)
    public AgentEmbedResponse getView(Long agentId) {
        Agent agent = agentService.getAgent(agentId);
        AgentEmbed embed = embedRepository.findByAgentId(agentId).orElse(null);
        return toResponse(agent, embed);
    }

    /** 后台保存嵌入配置（首次保存时自动创建记录） */
    @Transactional
    public AgentEmbedResponse update(Long agentId, Map<String, Object> body) {
        Agent agent = agentService.getAgent(agentId);
        AgentEmbed embed = embedRepository.findByAgentId(agentId)
                .orElseGet(() -> AgentEmbed.builder().agent(agent).build());

        if (body.containsKey("enabled")) {
            embed.setEnabled(Boolean.TRUE.equals(body.get("enabled")));
        }
        if (body.containsKey("title")) {
            embed.setTitle(cleanText(asString(body.get("title")), 200));
        }
        if (body.containsKey("welcomeMessage")) {
            embed.setWelcomeMessage(cleanText(asString(body.get("welcomeMessage")), 2000));
        }
        if (body.containsKey("icon")) {
            embed.setIcon(cleanText(asString(body.get("icon")), 500));
        }
        if (body.containsKey("themeColor")) {
            embed.setThemeColor(normalizeColor(asString(body.get("themeColor"))));
        }
        if (body.containsKey("position")) {
            embed.setPosition(normalizePosition(asString(body.get("position"))));
        }
        if (body.containsKey("allowedOrigins")) {
            embed.setAllowedOrigins(EmbedOriginPolicy.normalizeInput(asString(body.get("allowedOrigins"))));
        }
        if (body.containsKey("showBranding")) {
            embed.setShowBranding(!Boolean.FALSE.equals(body.get("showBranding")));
        }
        if (Boolean.TRUE.equals(embed.getEnabled()) && agent.getShareToken() == null) {
            throw new BizException(400, "请先生成分享链接，嵌入入口依赖分享令牌访问");
        }

        AgentEmbed saved = embedRepository.save(embed);
        log.info("嵌入配置已更新: agentId={}, enabled={}, position={}", agentId, saved.getEnabled(), saved.getPosition());
        return toResponse(agent, saved);
    }

    /**
     * 访客侧引导配置。未开启嵌入时返回 {@code enabled=false}，由加载器隐藏入口；
     * 来源不在白名单时返回 403，避免被任意站点直接复用令牌。
     */
    @Transactional(readOnly = true)
    public PublicEmbedConfigResponse publicConfig(String shareToken, String origin) {
        Agent agent = agentService.findByShareToken(shareToken);
        AgentEmbed embed = embedRepository.findByAgentId(agent.getId()).orElse(null);

        if (!Boolean.TRUE.equals(agent.getEnabled())) {
            return disabled(agent, "智能体已下线");
        }
        if (embed == null || !Boolean.TRUE.equals(embed.getEnabled())) {
            return disabled(agent, "该智能体未开启网页嵌入");
        }
        if (origin != null && !origin.isBlank() && !EmbedOriginPolicy.isAllowed(embed.getAllowedOrigins(), origin)) {
            log.warn("拒绝未授权的嵌入来源: agentId={}, origin={}", agent.getId(), origin);
            throw new BizException(403, "当前站点未被授权嵌入该智能体");
        }

        String name = agent.getName();
        return new PublicEmbedConfigResponse(
                true,
                null,
                name,
                safe(agent.getLogo()),
                safe(agent.getDescription()),
                firstNonBlank(embed.getTitle(), name),
                firstNonBlank(embed.getWelcomeMessage(), defaultWelcome(name)),
                safe(embed.getIcon()),
                colorOrDefault(embed.getThemeColor()),
                positionOrDefault(embed.getPosition()),
                !Boolean.FALSE.equals(embed.getShowBranding()),
                ShareLimits.ANONYMOUS_MAX_MESSAGES,
                ShareLimits.ANONYMOUS_MAX_CONVERSATIONS
        );
    }

    /** 浏览器 iframe 嵌入策略：未开启时禁止被任何页面嵌套 */
    @Transactional(readOnly = true)
    public String frameAncestorsPolicy(String shareToken) {
        AgentEmbed embed = embedRepository.findByShareToken(shareToken).orElse(null);
        if (embed == null) {
            return "frame-ancestors 'self'";
        }
        Agent agent = embed.getAgent();
        if (!Boolean.TRUE.equals(agent.getEnabled()) || !Boolean.TRUE.equals(embed.getEnabled())) {
            return "frame-ancestors 'none'";
        }
        return EmbedOriginPolicy.frameAncestors(embed.getAllowedOrigins());
    }

    private PublicEmbedConfigResponse disabled(Agent agent, String message) {
        return new PublicEmbedConfigResponse(
                false,
                message,
                agent.getName(),
                safe(agent.getLogo()),
                safe(agent.getDescription()),
                "",
                "",
                "",
                DEFAULT_THEME_COLOR,
                DEFAULT_POSITION,
                true,
                ShareLimits.ANONYMOUS_MAX_MESSAGES,
                ShareLimits.ANONYMOUS_MAX_CONVERSATIONS
        );
    }

    private AgentEmbedResponse toResponse(Agent agent, AgentEmbed embed) {
        boolean configured = embed != null;
        String name = agent.getName();
        return new AgentEmbedResponse(
                embed != null && Boolean.TRUE.equals(embed.getEnabled()),
                firstNonBlank(embed == null ? null : embed.getTitle(), name),
                firstNonBlank(embed == null ? null : embed.getWelcomeMessage(), defaultWelcome(name)),
                embed == null ? "" : safe(embed.getIcon()),
                colorOrDefault(embed == null ? null : embed.getThemeColor()),
                positionOrDefault(embed == null ? null : embed.getPosition()),
                embed == null ? "" : safe(embed.getAllowedOrigins()),
                embed == null || !Boolean.FALSE.equals(embed.getShowBranding()),
                configured,
                safe(agent.getShareToken())
        );
    }

    private String normalizeColor(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_THEME_COLOR;
        }
        String color = value.trim();
        if (!HEX_COLOR.matcher(color).matches()) {
            throw new BizException(400, "主题色需为 #RRGGBB 格式");
        }
        return color.toUpperCase(Locale.ROOT);
    }

    private String normalizePosition(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_POSITION;
        }
        String position = value.trim().toLowerCase(Locale.ROOT);
        if (!"left".equals(position) && !"right".equals(position)) {
            throw new BizException(400, "悬浮位置仅支持 left 或 right");
        }
        return position;
    }

    private String colorOrDefault(String value) {
        return value != null && HEX_COLOR.matcher(value).matches() ? value : DEFAULT_THEME_COLOR;
    }

    private String positionOrDefault(String value) {
        return "left".equalsIgnoreCase(value) ? "left" : DEFAULT_POSITION;
    }

    private String cleanText(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        if (text.isEmpty()) {
            return null;
        }
        return text.length() > maxLength ? text.substring(0, maxLength) : text;
    }

    private String asString(Object value) {
        return value instanceof String text ? text : null;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String firstNonBlank(String first, String fallback) {
        return first != null && !first.isBlank() ? first : fallback;
    }

    private String defaultWelcome(String name) {
        return "你好，我是「" + name + "」，有什么可以帮你？";
    }
}
