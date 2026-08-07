package com.adtech.poc.common.nettyserver;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;

import java.util.function.Supplier;


public final class NettyServerRunner {

    private NettyServerRunner() {
    }

    public static void run(String serviceName, int port, Supplier<ChannelHandler> handlerSupplier) throws InterruptedException {
        run(serviceName, port, handlerSupplier, 1024 * 1024);
    }

    public static void run(String serviceName, int port, Supplier<ChannelHandler> handlerSupplier, int maxContentLength) throws InterruptedException {
        EventLoopGroup bossGroup = new NioEventLoopGroup(1);
        EventLoopGroup workerGroup = new NioEventLoopGroup();
        try {
            ServerBootstrap b = new ServerBootstrap();
            b.group(bossGroup, workerGroup)
                    .channel(NioServerSocketChannel.class)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            ch.pipeline().addLast(new HttpServerCodec());
                            ch.pipeline().addLast(new HttpObjectAggregator(maxContentLength));
                            ch.pipeline().addLast(handlerSupplier.get());
                        }
                    });

            System.out.println(serviceName + " listening on :" + port);
            b.bind(port).sync().channel().closeFuture().sync();
        } finally {
            bossGroup.shutdownGracefully();
            workerGroup.shutdownGracefully();
        }
    }
}
