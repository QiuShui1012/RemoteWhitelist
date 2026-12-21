//#if JAVA < 11
//$$ package com.qiushui1012.mod.remotewhitelist.whitelist;
//$$
//$$ import java.net.URI;
//$$
//$$ import org.jspecify.annotations.Nullable;
//$$
//$$ import io.netty.bootstrap.Bootstrap;
//$$ import io.netty.channel.Channel;
//$$ import io.netty.channel.ChannelFuture;
//$$ import io.netty.channel.ChannelHandlerContext;
//$$ import io.netty.channel.ChannelInitializer;
//$$ import io.netty.channel.ChannelPipeline;
//$$ import io.netty.channel.EventLoopGroup;
//$$ import io.netty.channel.SimpleChannelInboundHandler;
//$$ import io.netty.channel.nio.NioEventLoopGroup;
//$$ import io.netty.channel.socket.SocketChannel;
//$$ import io.netty.channel.socket.nio.NioSocketChannel;
//$$ import io.netty.handler.codec.http.DefaultHttpHeaders;
//$$ import io.netty.handler.codec.http.HttpClientCodec;
//$$ import io.netty.handler.codec.http.HttpObjectAggregator;
//$$ import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
//$$ import io.netty.handler.codec.http.websocketx.WebSocketClientHandshaker;
//$$ import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakerFactory;
//$$ import io.netty.handler.codec.http.websocketx.WebSocketClientProtocolHandler;
//$$ import io.netty.handler.codec.http.websocketx.WebSocketFrame;
//$$ import io.netty.handler.codec.http.websocketx.WebSocketFrameAggregator;
//$$ import io.netty.handler.codec.http.websocketx.WebSocketVersion;
//$$ import io.netty.handler.ssl.SslContext;
//$$ import io.netty.handler.ssl.SslContextBuilder;
//$$
//$$ /** Java 8 使用游戏自带的 Netty，避免额外打包 WebSocket 客户端。 */
//$$ final class LegacyWebSocketReloader extends WsReloader {
//$$
//$$     private final EventLoopGroup group = new NioEventLoopGroup(1);
//$$
//$$     @Nullable
//$$     private volatile Channel channel;
//$$
//$$     LegacyWebSocketReloader(Settings settings, Runnable onEvent) {
//$$         super(settings, onEvent);
//$$     }
//$$
//$$     @Override
//$$     protected void connect(URI uri) throws java.io.IOException, InterruptedException {
//$$         boolean ssl = "wss".equalsIgnoreCase(uri.getScheme());
//$$         String host = uri.getHost();
//$$         int port = uri.getPort() != -1 ? uri.getPort() : (ssl ? 443 : 80);
//$$         DefaultHttpHeaders headers = new DefaultHttpHeaders();
//$$         String apiKey = this.apiKey();
//$$         if (!apiKey.isEmpty()) {
//$$             headers.set("Authorization", "Bearer " + apiKey);
//$$             headers.set("X-API-Key", apiKey);
//$$         }
//$$         WebSocketClientHandshaker handshaker = WebSocketClientHandshakerFactory.newHandshaker(
//$$             uri, WebSocketVersion.V13, null, true, headers, WsReloader.MAX_MESSAGE_BYTES);
//$$         final SslContext sslContext = ssl ? SslContextBuilder.forClient().build() : null;
//$$         Bootstrap bootstrap = new Bootstrap()
//$$             .group(this.group)
//$$             .channel(NioSocketChannel.class)
//$$             .handler(new ChannelInitializer<SocketChannel>() {
//$$                 @Override
//$$                 protected void initChannel(SocketChannel socketChannel) {
//$$                     ChannelPipeline pipeline = socketChannel.pipeline();
//$$                     if (sslContext != null) {
//$$                         pipeline.addLast(sslContext.newHandler(socketChannel.alloc(), host, port));
//$$                     }
//$$                     pipeline.addLast(new HttpClientCodec());
//$$                     pipeline.addLast(new HttpObjectAggregator(WsReloader.MAX_MESSAGE_BYTES));
//$$                     pipeline.addLast(new WebSocketClientProtocolHandler(handshaker));
//$$                     pipeline.addLast(new WebSocketFrameAggregator(WsReloader.MAX_MESSAGE_BYTES));
//$$                     pipeline.addLast(new FrameHandler());
//$$                 }
//$$             });
//$$         LegacyWebSocketReloader.LOGGER.info("Connecting to WebSocket {}", host);
//$$         ChannelFuture connection;
//$$         synchronized (this) {
//$$             if (this.isClosed()) {
//$$                 return;
//$$             }
//$$             connection = bootstrap.connect(host, port);
//$$             this.channel = connection.channel();
//$$         }
//$$         connection.sync();
//$$     }
//$$
//$$     @Override
//$$     protected void abort() {
//$$         Channel current = this.channel;
//$$         this.channel = null;
//$$         if (current != null) {
//$$             current.close();
//$$         }
//$$         this.group.shutdownGracefully();
//$$     }
//$$
//$$     private final class FrameHandler extends SimpleChannelInboundHandler<WebSocketFrame> {
//$$
//$$         @Override
//$$         protected void channelRead0(ChannelHandlerContext ctx, WebSocketFrame frame) {
//$$             if (frame instanceof TextWebSocketFrame) {
//$$                 LegacyWebSocketReloader.this.handleMessage(((TextWebSocketFrame) frame).text());
//$$             }
//$$         }
//$$
//$$         @Override
//$$         public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
//$$             if (evt == WebSocketClientProtocolHandler.ClientHandshakeStateEvent.HANDSHAKE_COMPLETE) {
//$$                 LegacyWebSocketReloader.this.onConnected(message -> ctx.writeAndFlush(new TextWebSocketFrame(message))
//$$                     .addListener(future -> {
//$$                         if (future.isSuccess()) {
//$$                             LegacyWebSocketReloader.this.resetReconnectDelay();
//$$                         } else {
//$$                             LegacyWebSocketReloader.LOGGER.warn("Failed to subscribe to WebSocket", future.cause());
//$$                             ctx.close();
//$$                         }
//$$                     }));
//$$                 LegacyWebSocketReloader.LOGGER.info(
//$$                     "Connected to whitelist WebSocket");
//$$             }
//$$             super.userEventTriggered(ctx, evt);
//$$         }
//$$
//$$         @Override
//$$         public void channelInactive(ChannelHandlerContext ctx) throws Exception {
//$$             LegacyWebSocketReloader.LOGGER.warn(
//$$                 "Whitelist WebSocket closed");
//$$             LegacyWebSocketReloader.this.scheduleReconnect();
//$$             super.channelInactive(ctx);
//$$         }
//$$
//$$         @Override
//$$         public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
//$$             LegacyWebSocketReloader.LOGGER.warn(
//$$                 "Whitelist WebSocket error", cause);
//$$             ctx.close();
//$$         }
//$$     }
//$$ }
//#endif
