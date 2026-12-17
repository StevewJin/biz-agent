package fun.jinwei.ai.biz.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.jinwei.ai.biz.dto.response.ApiResponse;
import fun.jinwei.ai.biz.setup.SetupPhase;
import fun.jinwei.ai.biz.setup.SetupService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 安装 / 升级守卫。
 *
 * <p>未就绪时：</p>
 * <ul>
 *   <li>浏览器页面访问统一 302 到 {@code /setup}（公开分享 / 嵌入页面除外）；</li>
 *   <li>业务 API 返回 503，仅放行安装向导、登录认证与公开分享接口；</li>
 *   <li>静态资源与探针接口不受影响，保证向导页可以正常加载。</li>
 * </ul>
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class SetupGuardFilter extends OncePerRequestFilter {

    private final SetupService setupService;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }
        String path = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }

        if (path.startsWith("/api/") || path.equals("/api")) {
            if (isSetupApi(path) || isPublicApi(path)) {
                filterChain.doFilter(request, response);
                return;
            }
            SetupPhase phase = currentPhase();
            if (phase == null || phase == SetupPhase.READY) {
                filterChain.doFilter(request, response);
                return;
            }
            writeUnavailable(response, phase);
            return;
        }

        if (path.startsWith("/actuator") || path.startsWith("/ws/") || path.contains(".")) {
            filterChain.doFilter(request, response);
            return;
        }

        // 浏览器页面导航（/、/login、/admin/** 等）在未就绪时跳转到安装向导
        if (!HttpMethod.GET.matches(request.getMethod()) && !HttpMethod.HEAD.matches(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }
        if (!acceptsHtml(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        if (path.equals("/setup") || path.startsWith("/setup/")
                || path.startsWith("/agent/") || path.startsWith("/embed/")) {
            filterChain.doFilter(request, response);
            return;
        }
        SetupPhase phase = currentPhase();
        if (phase != null && phase != SetupPhase.READY) {
            response.sendRedirect(contextPath + "/setup");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean isSetupApi(String path) {
        return path.equals("/api/setup") || path.startsWith("/api/setup/");
    }

    private boolean isPublicApi(String path) {
        return path.startsWith("/api/auth/")
                || path.equals("/api/extensions/renderers")
                || path.startsWith("/api/agent/public/");
    }

    private boolean acceptsHtml(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        return accept != null && accept.toLowerCase().contains(MediaType.TEXT_HTML_VALUE);
    }

    private SetupPhase currentPhase() {
        try {
            return setupService.getStatus().getPhase();
        } catch (Exception e) {
            log.error("读取安装状态失败: {}", e.getMessage());
            return null;
        }
    }

    private void writeUnavailable(HttpServletResponse response, SetupPhase phase) throws IOException {
        String message = switch (phase) {
            case INSTALL -> "系统尚未完成安装，请先访问 /setup 完成安装向导";
            case UPGRADE -> "系统需要升级数据库，请先由管理员在 /setup 完成升级";
            case DATABASE_UNAVAILABLE -> "平台数据库当前不可用，请检查数据库服务后刷新页面";
            case INCOMPATIBLE -> "数据库版本或类型与当前应用不兼容，请前往 /setup 查看详情";
            case READY -> "";
        };
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-store");
        objectMapper.writeValue(response.getOutputStream(), ApiResponse.error(503, message));
    }
}
