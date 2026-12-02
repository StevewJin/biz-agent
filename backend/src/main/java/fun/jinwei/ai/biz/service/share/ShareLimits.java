package fun.jinwei.ai.biz.service.share;

/**
 * 匿名分享 / 嵌入的统一额度常量。
 */
public final class ShareLimits {

    /** 匿名访客可发送的消息总数 */
    public static final int ANONYMOUS_MAX_MESSAGES = 3;

    /** 匿名访客可创建的对话数 */
    public static final int ANONYMOUS_MAX_CONVERSATIONS = 1;

    private ShareLimits() {
    }
}
