package fun.jinwei.ai.biz.repository;

import fun.jinwei.ai.biz.entity.AgentEmbed;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface AgentEmbedRepository extends JpaRepository<AgentEmbed, Long> {

    Optional<AgentEmbed> findByAgentId(Long agentId);

    /** 公开嵌入入口只需分享令牌，直接联表取出智能体，避免二次查询 */
    @Query("select e from AgentEmbed e join fetch e.agent a where a.shareToken = :shareToken")
    Optional<AgentEmbed> findByShareToken(@Param("shareToken") String shareToken);
}
