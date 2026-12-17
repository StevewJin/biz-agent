package fun.jinwei.ai.biz.extension;

import fun.jinwei.ai.biz.setup.SetupCompletedEvent;
import fun.jinwei.ai.biz.setup.SetupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动时导入内置扩展包并加载扩展包运行时。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExtensionBootstrapRunner implements ApplicationRunner {

    private final ExtensionInstaller installer;
    private final ExtensionRuntime runtime;
    private final SetupService setupService;

    @Override
    public void run(ApplicationArguments args) {
        if (!setupService.isReady()) {
            log.info("系统尚未完成安装 / 升级，暂不导入内置扩展包");
            return;
        }
        bootstrapSafely();
    }

    /** 安装 / 升级完成后重新导入并加载扩展包 */
    @EventListener(SetupCompletedEvent.class)
    public void onSetupCompleted() {
        bootstrapSafely();
    }

    private void bootstrapSafely() {
        try {
            installer.bootstrapBuiltin();
        } catch (Exception e) {
            log.error("内置扩展包导入失败: {}", e.getMessage(), e);
        }
        try {
            runtime.reloadAll();
        } catch (Exception e) {
            log.warn("加载内置扩展包失败（安装 / 升级完成后会重试）: {}", e.getMessage());
        }
    }
}
