package fun.jinwei.ai.biz.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.ArrayList;
import java.util.List;

/**
 * 跨域配置。
 *
 * <p>默认不放开任何跨域来源（前后端同源部署或走 Vite 代理）。需要独立前端域名时，
 * 通过 {@code app.security.cors.allowed-origins} 显式配置，禁止使用 {@code *}。</p>
 */
@Configuration
public class CorsConfig {

    @Value("${app.security.cors.allowed-origins:}")
    private String allowedOrigins;

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = parseOrigins(allowedOrigins);
        // 空列表表示仅允许同源
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Data-Context"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        /*
         * 嵌入引导配置需要对宿主站点开放：embed.js 由第三方页面加载，
         * 只有拿到悬浮按钮的外观配置才能渲染入口。
         * 该路径只返回展示字段、不携带凭证，会话本身仍在同源 iframe 内完成，
         * 因此这里放开来源但禁止携带 Cookie。
         */
        CorsConfiguration embedConfig = new CorsConfiguration();
        embedConfig.setAllowedOriginPatterns(List.of("*"));
        embedConfig.setAllowedMethods(List.of("GET", "OPTIONS"));
        embedConfig.setAllowedHeaders(List.of("Content-Type"));
        embedConfig.setAllowCredentials(false);
        embedConfig.setMaxAge(1800L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // 更具体的规则需先注册：匹配按注册顺序进行
        source.registerCorsConfiguration("/api/agent/public/*/embed-config", embedConfig);
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }

    private List<String> parseOrigins(String raw) {
        List<String> result = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return result;
        }
        for (String item : raw.split(",")) {
            String origin = item.trim();
            if (origin.isEmpty() || "*".equals(origin)) {
                // 明确拒绝通配符与带凭证的组合
                continue;
            }
            result.add(origin);
        }
        return result;
    }
}
