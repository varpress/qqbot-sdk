package qqbot.sdk.gateway;

/**
 * 入站消息回调接口。Gateway 在收到 C2C_MESSAGE_CREATE、GROUP_AT_MESSAGE_CREATE、AT_MESSAGE_CREATE、DIRECT_MESSAGE_CREATE 后，
 * 将事件转成 {@link InboundMessageEvent} 并调用本接口。应用可在此根据 type/content/attachments 调用 {@link Gateway} 发送回复。
 * <p>
 * 账号、配置、日志等通过 {@link GatewayContext#getAccount()} 等获取，无需单独传 account 参数。
 * 在 QQGatewayClient 内为同步调用；若上层有队列或线程池，应在 handler 内自行派发，避免长时间阻塞心跳与收包线程。
 */
@FunctionalInterface
public interface GatewayMessageHandler {

    /**
     * 收到一条入站消息时调用。
     *
     * @param ctx   当前连接上下文（含 account、cfg、log 等，发消息可用 {@code ctx.getAccount()} 或直接使用 {@link Gateway} 无 account 重载）
     * @param event 统一格式的入站消息（type、senderId、content、messageId、attachments 等）
     */
    void onMessage(GatewayContext ctx, InboundMessageEvent event);
}
