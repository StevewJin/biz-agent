package fun.jinwei.ai.biz.setup;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 首次安装请求：数据库连接 + 首个管理员账号。
 */
@Data
public class SetupInstallRequest {
    private String dbType;
    private String jdbcUrl;
    private String username;
    /** 留空则使用当前生效配置（环境变量 / 配置文件）中的口令 */
    private String password;

    @NotBlank(message = "管理员用户名不能为空")
    @Size(min = 3, max = 50, message = "管理员用户名长度 3-50 个字符")
    private String adminUsername;

    @NotBlank(message = "管理员邮箱不能为空")
    @Email(message = "管理员邮箱格式不正确")
    @Size(max = 100, message = "管理员邮箱长度不能超过 100 个字符")
    private String adminEmail;

    @NotBlank(message = "管理员密码不能为空")
    @Size(min = 6, max = 100, message = "管理员密码长度 6-100 个字符")
    private String adminPassword;
}
