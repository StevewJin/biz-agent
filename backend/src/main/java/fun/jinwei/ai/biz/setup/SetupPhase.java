package fun.jinwei.ai.biz.setup;

/**
 * 安装 / 升级向导状态。
 */
public enum SetupPhase {
    /** 首次安装：数据库为空或尚未初始化 */
    INSTALL,
    /** 已有安装，但数据库 schema 版本低于当前应用支持的版本 */
    UPGRADE,
    /** 已完成安装 / 升级，可以正常使用 */
    READY,
    /** 已安装过但数据库不可连接，或数据库状态异常（不允许公开重新安装） */
    DATABASE_UNAVAILABLE,
    /** 数据库版本高于当前应用，或数据库类型暂不支持 */
    INCOMPATIBLE
}
