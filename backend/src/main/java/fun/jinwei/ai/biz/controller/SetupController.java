package fun.jinwei.ai.biz.controller;

import fun.jinwei.ai.biz.dto.response.ApiResponse;
import fun.jinwei.ai.biz.security.AccessGuard;
import fun.jinwei.ai.biz.setup.SetupDatabaseRequest;
import fun.jinwei.ai.biz.setup.SetupDatabaseTestResult;
import fun.jinwei.ai.biz.setup.SetupInstallRequest;
import fun.jinwei.ai.biz.setup.SetupPhase;
import fun.jinwei.ai.biz.setup.SetupService;
import fun.jinwei.ai.biz.setup.SetupStatus;
import fun.jinwei.ai.biz.setup.SetupUpgradeResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 安装 / 升级向导接口。
 *
 * <p>安全约定：状态查询公开；首次安装（数据库为空且无安装记录）允许匿名完成；
 * 其他任何会修改配置或数据库的操作都要求管理员身份。</p>
 */
@RestController
@RequestMapping("/api/setup")
@RequiredArgsConstructor
public class SetupController {

    private final SetupService setupService;

    /** 当前安装 / 升级状态（公开，供前端判断是否跳转到向导页） */
    @GetMapping("/status")
    public ApiResponse<SetupStatus> status() {
        return ApiResponse.success(setupService.getStatus());
    }

    /** 测试数据库连接（首次安装阶段公开，其余阶段要求管理员） */
    @PostMapping("/database/test")
    public ApiResponse<SetupDatabaseTestResult> testDatabase(
            @RequestBody SetupDatabaseRequest request, Authentication auth) {
        SetupStatus status = setupService.getStatus();
        if (status.getPhase() != SetupPhase.INSTALL) {
            AccessGuard.requireAdmin(auth);
        }
        return ApiResponse.success(setupService.testDatabase(request));
    }

    /** 执行首次安装并创建首个管理员（仅在首次安装阶段可用） */
    @PostMapping("/install")
    public ApiResponse<SetupStatus> install(@Valid @RequestBody SetupInstallRequest request) {
        return ApiResponse.success(setupService.install(request));
    }

    /** 执行数据库升级（要求管理员已登录） */
    @PostMapping("/upgrade")
    public ApiResponse<SetupUpgradeResult> upgrade(Authentication auth) {
        AccessGuard.requireAdmin(auth);
        return ApiResponse.success(setupService.upgrade());
    }
}
