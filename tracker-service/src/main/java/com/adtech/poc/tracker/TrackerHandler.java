package com.adtech.poc.tracker;

import com.adtech.poc.common.model.events.AdRequestEvent;
import com.adtech.poc.common.model.events.BidEvent;
import com.adtech.poc.common.model.events.TrackingEvent;
import com.adtech.poc.common.util.JsonUtil;
import com.adtech.poc.common.util.Topics;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.util.CharsetUtil;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;

import java.util.List;
import java.util.Map;


public class TrackerHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

    private final KafkaProducer<String, String> producer;

    public TrackerHandler(KafkaProducer<String, String> producer) {
        this.producer = producer;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) {
        QueryStringDecoder decoder = new QueryStringDecoder(req.uri());
        String path = decoder.path();

        if (req.method() == HttpMethod.POST && path.equals("/log/request")) {
            AdRequestEvent event = JsonUtil.fromJson(req.content().toString(CharsetUtil.UTF_8), AdRequestEvent.class);
//            producer.send(new ProducerRecord<>(Topics.AD_REQUEST_EVENTS, event.requestId(), JsonUtil.toJson(event)));
            producer.send(
                    new ProducerRecord<>(
                            Topics.AD_REQUEST_EVENTS,
                            event.requestId(),
                            JsonUtil.toJson(event)
                    ),
                    (metadata, exception) -> {
                        if (exception != null) {
                            exception.printStackTrace();
                        } else {
                            System.out.println(
                                    "AdRequestEvent written: "
                                            + event.requestId()
                                            + " partition="
                                            + metadata.partition()
                                            + " offset="
                                            + metadata.offset()
                            );
                        }
                    }
            );
            respond(ctx, HttpResponseStatus.NO_CONTENT);
            return;
        }

        if (req.method() == HttpMethod.POST && path.equals("/log/bid")) {
            BidEvent event = JsonUtil.fromJson(req.content().toString(CharsetUtil.UTF_8), BidEvent.class);
//            producer.send(new ProducerRecord<>(Topics.BID_EVENTS, event.requestId(), JsonUtil.toJson(event)));
            producer.send(
                    new ProducerRecord<>(
                            Topics.BID_EVENTS,
                            event.requestId(),
                            JsonUtil.toJson(event)
                    ),
                    (metadata, exception) -> {
                        if (exception != null) {
                            exception.printStackTrace();
                        } else {
                            System.out.println(
                                    "BidEvent written: "
                                            + event.requestId()
                                            + " partition="
                                            + metadata.partition()
                                            + " offset="
                                            + metadata.offset()
                            );
                        }
                    }
            );
            respond(ctx, HttpResponseStatus.NO_CONTENT);
            return;
        }

        if (req.method() == HttpMethod.GET && path.equals("/track")) {
            Map<String, List<String>> params = decoder.parameters();
            String requestId = firstOrDefault(params, "requestId", "unknown");
            String publisherId = firstOrDefault(params, "publisherId", "unknown");
            String adId = firstOrDefault(params, "adId", "unknown");
            String eventType = firstOrDefault(params, "event", "unknown");
            TrackingEvent event = new TrackingEvent(requestId, publisherId, adId, eventType, System.currentTimeMillis());
            //producer.send(new ProducerRecord<>(Topics.TRACKING_EVENTS, requestId, JsonUtil.toJson(event)));
            producer.send(
                    new ProducerRecord<>(
                            Topics.TRACKING_EVENTS,
                            event.requestId(),
                            JsonUtil.toJson(event)
                    ),
                    (metadata, exception) -> {
                        if (exception != null) {
                            exception.printStackTrace();
                        } else {
                            System.out.println(
                                    "TrackingEvent written: "
                                            + event.requestId()
                                            + " partition="
                                            + metadata.partition()
                                            + " offset="
                                            + metadata.offset()
                            );
                        }
                    }
            );
            respond(ctx, HttpResponseStatus.NO_CONTENT);
            return;
        }

        respond(ctx, HttpResponseStatus.NOT_FOUND);
    }

    private String firstOrDefault(Map<String, List<String>> params, String key, String def) {
        List<String> v = params.get(key);
        return (v == null || v.isEmpty()) ? def : v.get(0);
    }

    private void respond(ChannelHandlerContext ctx, HttpResponseStatus status) {
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.EMPTY_BUFFER);
        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
    }
}
