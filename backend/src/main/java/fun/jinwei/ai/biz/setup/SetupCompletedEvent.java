package fun.jinwei.ai.biz.setup;

/**
 * 安装或升级完成后发布，用于触发内置技能 / 扩展包 / LLM 供应商等初始化。
 */
public record SetupCompletedEvent(SetupPhase phase) {
}
