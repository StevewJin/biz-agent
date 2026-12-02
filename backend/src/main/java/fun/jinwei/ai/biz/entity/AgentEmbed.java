package fun.jinwei.ai.biz.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * 智能体网页嵌入配置。
 *
 * <p>与 {@link Agent} 一对一：一个智能体最多一条嵌入配置，未创建时按默认值展示。
 * 嵌入使用智能体的 {@code share_token} 作为公开访问凭证，配置只影响展示形态与来源限制。</p>
 */
@Entity
@Table(name = "ba_agent_embeds")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class AgentEmbed {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "agent_id", nullable = false, unique = true)
    private Agent agent;

    /** 是否开启网页嵌入 */
    @Column(nullable = false)
    @Builder.Default
    private Boolean enabled = false;

    /** 悬浮窗标题，为空时回退为智能体名称 */
    @Column(name = "embed_title", length = 200)
    private String title;

    /** 欢迎语，为空时回退为默认问候 */
    @Column(name = "welcome_message", length = 2000)
    private String welcomeMessage;

    /** 图标：emoji 文本或图片 URL；为空时使用智能体 logo 或平台默认图标 */
    @Column(length = 500)
    private String icon;

    /** 主题色，#RRGGBB */
    @Column(name = "theme_color", length = 20)
    @Builder.Default
    private String themeColor = "#6366F1";

    /** 悬浮位置：left / right */
    @Column(length = 20)
    @Builder.Default
    private String position = "right";

    /** 允许嵌入的域名，逗号分隔；为空表示不限制 */
    @Column(name = "allowed_origins", length = 2000)
    private String allowedOrigins;

    /** 是否在聊天面板底部展示 Powered by BizAgent */
    @Column(name = "show_branding", nullable = false)
    @Builder.Default
    private Boolean showBranding = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
