//#if JAVA < 11
//$$ package com.qiushui1012.mod.remotewhitelist.whitelist;
//$$
//$$ import java.net.URI;
//$$ import java.util.List;
//$$
//$$ import javax.annotation.Nullable;
//$$
//$$ import io.netty.bootstrap.Bootstrap;
//$$ import io.netty.channel.Channel;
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
//$$ import io.netty.handler.codec.http.websocketx.WebSocketVersion;
//$$ import io.netty.handler.ssl.SslContext;
//$$ import io.netty.handler.ssl.SslContextBuilder;
//$$
//$$ /**
//$$  * Java 8 上的 {@link WsReloader} 实现。
//$$  *
//$$  * <p>Java 8 没有 {@code java.net.http}，而 1.14–1.16 的 Minecraft 恰好依赖
//$$  * {@code io.netty:netty-all}（其中包含 netty 的 WebSocket 客户端），因此这里用
//$$  * netty 完成握手与帧收发，不需要额外打包第三方库。Java 11+ 的节点改用 JDK 实现
//$$  * （{@link WebSocketReloader}），本文件在那些节点上会被预处理掉。</p>
//$$  */
//$$ public final class LegacyWebSocketReloader extends WsReloader {
//$$
//$$     private static final int MAX_FRAME_PAYLOAD = 65536;
//$$
//$$     private final EventLoopGroup group = new NioEventLoopGroup(1);
//$$
//$$     @Nullable
//$$     private volatile Channel channel;
//$$
//$$     public LegacyWebSocketReloader(String url, String apiKey, List<String> eventTypes,
//$$         boolean reconnect, Runnable onEvent) {
//$$         super(url, apiKey, eventTypes, reconnect, onEvent);
//$$     }
//$$
//$$     @Override
//$$     protected void connect() {
//$$         if (this.isClosed()) {
//$$             return;
//$$         }
//$$         URI uri = URI.create(this.url());
//$$         boolean ssl = "wss".equalsIgnoreCase(uri.getScheme());
//$$         String host = uri.getHost();
//$$         int port = uri.getPort() != -1 ? uri.getPort() : (ssl ? 443 : 80);
//$$         DefaultHttpHeaders headers = new DefaultHttpHeaders();
//$$         String apiKey = this.apiKey();
//$$         if (!apiKey.isEmpty()) {
//$$             headers.set("Authorization", "Bearer " + apiKey);
//$$         }
//$$         WebSocketClientHandshaker handshaker = WebSocketClientHandshakerFactory.newHandshaker(
//$$             uri, WebSocketVersion.V13, null, true, headers, LegacyWebSocketReloader.MAX_FRAME_PAYLOAD);
//$$         try {
//$$             final SslContext sslContext = ssl ? SslContextBuilder.forClient().build() : null;
//$$             final String hostName = host;
//$$             final int portNumber = port;
//$$             Bootstrap bootstrap = new Bootstrap()
//$$                 .group(this.group)
//$$                 .channel(NioSocketChannel.class)
//$$                 .handler(new ChannelInitializer<SocketChannel>() {
//$$                     @Override
//$$                     protected void initChannel(SocketChannel socketChannel) {
//$$                         ChannelPipeline pipeline = socketChannel.pipeline();
//$$                         if (sslContext != null) {
//$$                             pipeline.addLast(sslContext.newHandler(socketChannel.alloc(), hostName, portNumber));
//$$                         }
//$$                         pipeline.addLast(new HttpClientCodec());
//$$                         pipeline.addLast(new HttpObjectAggregator(LegacyWebSocketReloader.MAX_FRAME_PAYLOAD));
//$$                         pipeline.addLast(new WebSocketClientProtocolHandler(handshaker));
//$$                         pipeline.addLast(new FrameHandler());
//$$                     }
//$$                 });
//$$             LegacyWebSocketReloader.LOGGER.info("Connecting to WebSocket {}", this.url());
//$$             this.channel = bootstrap.connect(host, port).sync().channel();
//$$         } catch (InterruptedException e) {
//$$             Thread.currentThread().interrupt();
//$$         } catch (Exception e) {
//$$             LegacyWebSocketReloader.LOGGER.warn(
//$$                 "Failed to connect to WebSocket {}: {}", this.url(), e.toString());
//$$             this.scheduleReconnect();
//$$         }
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
//$$                 LegacyWebSocketReloader.this.onConnected();
//$$                 LegacyWebSocketReloader.LOGGER.info(
//$$                     "Connected to WebSocket {}", LegacyWebSocketReloader.this.url());
//$$             }
//$$             super.userEventTriggered(ctx, evt);
//$$         }
//$$
//$$         @Override
//$$         public void channelInactive(ChannelHandlerContext ctx) throws Exception {
//$$             LegacyWebSocketReloader.LOGGER.warn(
//$$                 "WebSocket {} closed", LegacyWebSocketReloader.this.url());
//$$             LegacyWebSocketReloader.this.scheduleReconnect();
//$$             super.channelInactive(ctx);
//$$         }
//$$
//$$         @Override
//$$         public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
//$$             LegacyWebSocketReloader.LOGGER.warn(
//$$                 "WebSocket {} error: {}", LegacyWebSocketReloader.this.url(), cause.toString());
//$$             ctx.close();
//$$         }
//$$     }
//$$ }
//#endif
