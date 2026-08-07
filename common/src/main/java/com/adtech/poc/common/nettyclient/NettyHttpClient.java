package com.adtech.poc.common.nettyclient;

import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.util.CharsetUtil;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class NettyHttpClient implements AutoCloseable {

    public record HttpResult(int statusCode, String body) {}

    private final EventLoopGroup group;
    private final boolean ownsGroup;

    public NettyHttpClient() {
        this.group = new NioEventLoopGroup();
        this.ownsGroup = true;
    }

    /** Share an existing event loop group (e.g. a server's own worker group) instead of spinning up a new one. */
    public NettyHttpClient(EventLoopGroup group) {
        this.group = group;
        this.ownsGroup = false;
    }

    public CompletableFuture<HttpResult> post(String url, String jsonBody, long timeoutMs) {
        return send(url, HttpMethod.POST, jsonBody, timeoutMs);
    }

    public CompletableFuture<HttpResult> get(String url, long timeoutMs) {
        return send(url, HttpMethod.GET, null, timeoutMs);
    }

    private CompletableFuture<HttpResult> send(String urlStr, HttpMethod method, String body, long timeoutMs) {
        CompletableFuture<HttpResult> future = new CompletableFuture<>();
        try {
            URI uri = URI.create(urlStr);
            String host = uri.getHost();
            int port = uri.getPort() == -1 ? 80 : uri.getPort();
            String pathAndQuery = uri.getRawPath() + (uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "");
            byte[] bodyBytes = body != null ? body.getBytes(StandardCharsets.UTF_8) : new byte[0];

            Bootstrap bootstrap = new Bootstrap();
            bootstrap.group(group)
                    .channel(NioSocketChannel.class)
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) timeoutMs)
                    .handler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            ch.pipeline().addLast(new HttpClientCodec());
                            ch.pipeline().addLast(new HttpObjectAggregator(1024 * 1024));
                            ch.pipeline().addLast(new ReadTimeoutHandler(timeoutMs, TimeUnit.MILLISECONDS));
                            ch.pipeline().addLast(new SimpleChannelInboundHandler<FullHttpResponse>() {
                                @Override
                                protected void channelRead0(ChannelHandlerContext ctx, FullHttpResponse msg) {
                                    future.complete(new HttpResult(msg.status().code(), msg.content().toString(CharsetUtil.UTF_8)));
                                    ctx.close();
                                }

                                @Override
                                public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                                    future.completeExceptionally(cause);
                                    ctx.close();
                                }
                            });
                        }
                    });

            bootstrap.connect(host, port).addListener((ChannelFutureListener) connectFuture -> {
                if (!connectFuture.isSuccess()) {
                    future.completeExceptionally(connectFuture.cause());
                    return;
                }
                Channel channel = connectFuture.channel();
                FullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, method, pathAndQuery,
                        Unpooled.wrappedBuffer(bodyBytes));
                request.headers().set(HttpHeaderNames.HOST, host);
                request.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/json");
                request.headers().set(HttpHeaderNames.CONTENT_LENGTH, bodyBytes.length);
                request.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
                channel.writeAndFlush(request);
            });
        } catch (Exception e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    @Override
    public void close() {
        if (ownsGroup) {
            group.shutdownGracefully();
        }
    }
}
