package fun.jinwei.ai.biz.config;

import fun.jinwei.ai.biz.service.embed.AgentEmbedService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 嵌入页面的防点击劫持策略。
 *
 * <p>普通页面维持 {@code X-Frame-Options: SAMEORIGIN}；嵌入聊天页
 * {@code /embed/{shareToken}} 改用 {@code CSP frame-ancestors}，
 * 按该智能体配置的域名白名单放行，未开启嵌入时禁止被任何页面嵌套。</p>
 *
 * <p>该过滤器注册在 Spring Security 之后（order = 0），因此 Security
 * 必须关闭默认的 {@code X-Frame-Options: DENY}，改由这里统一设置。</p>
 */
@Slf4j
@Component
@Order(EmbedFramePolicyFilter.FILTER_ORDER)
public class EmbedFramePolicyFilter extends OncePerRequestFilter {

    static final int FILTER_ORDER = 0;

    private static final String EMBED_PREFIX = "/embed/";
    private static final String TOKEN_PATTERN = "[0-9a-zA-Z-]{1,64}";

    private final AgentEmbedService agentEmbedService;

    public EmbedFramePolicyFilter(AgentEmbedService agentEmbedService) {
        this.agentEmbedService = agentEmbedService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();

        if ("GET".equalsIgnoreCase(request.getMethod()) && path.startsWith(EMBED_PREFIX)) {
            String token = path.substring(EMBED_PREFIX.length());
            int slash = token.indexOf('/');
            if (slash >= 0) {
                token = token.substring(0, slash);
            }
            String policy = "frame-ancestors 'none'";
            if (token.matches(TOKEN_PATTERN)) {
                try {
                    policy = agentEmbedService.frameAncestorsPolicy(token);
                } catch (Exception e) {
                    log.warn("读取嵌入页面策略失败，按禁止嵌套处理: {}", e.getMessage());
                }
            }
            response.setHeader("Content-Security-Policy", policy);
        } else {
            // 与非嵌入页面保持一致的防点击劫持基线
            response.setHeader("X-Frame-Options", "SAMEORIGIN");
        }

        filterChain.doFilter(request, response);
    }
}
