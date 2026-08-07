package com.adtech.poc.ssp;

import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.util.CharsetUtil;


public class SspHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

    private final SspRequestOrchestrator orchestrator;

    public SspHandler(SspRequestOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) {
        QueryStringDecoder decoder = new QueryStringDecoder(req.uri());
        if (!decoder.path().equals("/vast")) {
            sendResponse(ctx, HttpResponseStatus.NOT_FOUND, "not found");
            return;
        }

        orchestrator.handle(decoder.parameters())
                .whenComplete((vastXml, ex) -> {
                    if (ex != null) {
                        sendResponse(ctx, HttpResponseStatus.INTERNAL_SERVER_ERROR, "<VAST version=\"3.0\"/>");
                    } else {
                        sendResponse(ctx, HttpResponseStatus.OK, vastXml);
                    }
                });
    }

    private void sendResponse(ChannelHandlerContext ctx, HttpResponseStatus status, String body) {
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status,
                Unpooled.copiedBuffer(body, CharsetUtil.UTF_8));
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/xml; charset=UTF-8");
        response.headers().set(HttpHeaderNames.CONTENT_LENGTH, response.content().readableBytes());
        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
    }
}
