package fun.jinwei.ai.biz.setup;

import lombok.Data;

/**
 * 测试数据库连接请求。
 */
@Data
public class SetupDatabaseRequest {
    private String dbType;
    private String jdbcUrl;
    private String username;
    private String password;
}
