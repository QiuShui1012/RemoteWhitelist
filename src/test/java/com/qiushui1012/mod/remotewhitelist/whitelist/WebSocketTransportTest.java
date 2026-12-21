// 1.19 至 1.21.8 的游戏依赖缺少回环服务端所需的 netty-codec-http。
//#if MC < 1_19_00 || MC >= 1_21_11

package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.qiushui1012.mod.remotewhitelist.util.Jsons;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.websocketx.ContinuationWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import org.junit.Assert;
import org.junit.Test;

/** 通过本地回环连接验证各目标实际使用的 WebSocket 客户端。 */
public class WebSocketTransportTest {

    @Test
    public void authenticatesAndLimitsCompleteMessagesAcrossFragments() throws Exception {
        NioEventLoopGroup loop = new NioEventLoopGroup(1);
        Peer peer = new Peer();
        try {
            Channel server = new ServerBootstrap().group(loop).channel(NioServerSocketChannel.class)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel channel) {
                        channel.pipeline().addLast(new HttpServerCodec(), new HttpObjectAggregator(8192),
                            new WebSocketServerProtocolHandler("/"), peer);
                    }
                }).bind("127.0.0.1", 0).sync().channel();
            int port = ((InetSocketAddress) server.localAddress()).getPort();
            AtomicInteger reloads = new AtomicInteger();
            WsReloader.Settings settings = new WsReloader.Settings(
                "ws://127.0.0.1:" + port + "/", "example", Collections.emptyList(), true, false);
            WsReloader client = WsReloader.create(settings, reloads::incrementAndGet);
            try {
                client.start();
                HttpHeaders headers = peer.headers.get(10, TimeUnit.SECONDS);
                Assert.assertEquals("Bearer example", headers.get("Authorization"));
                Assert.assertEquals("example", headers.get("X-API-Key"));
                Channel socket = peer.subscribed.get(10, TimeUnit.SECONDS);
                socket.write(new TextWebSocketFrame("{\"type\":\"subscribed\"}"));
                socket.write(new TextWebSocketFrame(false, 0, "{\"type\":\"event\",\"event\":\"whitelist."));
                socket.write(new ContinuationWebSocketFrame(true, 0, "changed\"}"));

                // 每一帧都在限制内，合并后的字节数超限，字符数仍在限制内。
                String fragment = String.join("", Collections.nCopies(11_000, "例"));
                socket.write(new TextWebSocketFrame(false, 0, fragment));
                socket.writeAndFlush(new ContinuationWebSocketFrame(true, 0, fragment)).sync();
                Assert.assertTrue(socket.closeFuture().await(10, TimeUnit.SECONDS));
                Assert.assertEquals(1, reloads.get());
            } finally {
                client.close();
            }
        } finally {
            loop.shutdownGracefully(0, 5, TimeUnit.SECONDS).sync();
        }
    }

    private static final class Peer extends SimpleChannelInboundHandler<TextWebSocketFrame> {
        private final CompletableFuture<HttpHeaders> headers = new CompletableFuture<>();
        private final CompletableFuture<Channel> subscribed = new CompletableFuture<>();

        @Override
        public void userEventTriggered(ChannelHandlerContext ctx, Object event) throws Exception {
            if (event instanceof WebSocketServerProtocolHandler.HandshakeComplete) {
                this.headers.complete(((WebSocketServerProtocolHandler.HandshakeComplete) event).requestHeaders());
            }
            super.userEventTriggered(ctx, event);
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame message) {
            if (Jsons.parse(message.text()).equals(Jsons.parse("{\"type\":\"subscribe\"}"))) {
                this.subscribed.complete(ctx.channel());
            }
        }
    }
}
//#endif
