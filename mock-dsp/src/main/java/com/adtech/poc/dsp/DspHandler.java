package com.adtech.poc.dsp;

import com.adtech.poc.common.model.openrtb.Bid;
import com.adtech.poc.common.model.openrtb.BidRequest;
import com.adtech.poc.common.model.openrtb.BidResponse;
import com.adtech.poc.common.model.openrtb.Imp;
import com.adtech.poc.common.model.openrtb.SeatBid;
import com.adtech.poc.common.model.openrtb.Video;
import com.adtech.poc.common.util.JsonUtil;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;


public class DspHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

    private final String dspName;
    private final double fillRate;
    private final double wrapperRate;
    private final String publicBaseUrl;
    private final CampaignRepository campaignRepository;
    private final Random random = new Random();

    public DspHandler(String dspName, double fillRate, double wrapperRate, String publicBaseUrl, CampaignRepository campaignRepository) {
        this.dspName = dspName;
        this.fillRate = fillRate;
        this.wrapperRate = wrapperRate;
        this.publicBaseUrl = publicBaseUrl;
        this.campaignRepository = campaignRepository;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) {
        if (req.uri().startsWith("/bid")) {
            handleBid(ctx, req);
            return;
        }
        if (req.uri().startsWith("/win")) {
            handleWin(ctx, req);
            return;
        }
        if (req.uri().startsWith("/vast_wrapper")) {
            handleVastWrapper(ctx, req);
            return;
        }
        sendJson(ctx, HttpResponseStatus.NOT_FOUND, "{}");
    }

    private void handleBid(ChannelHandlerContext ctx, FullHttpRequest req) {

        System.out.println("\n======================================================");
        System.out.println("[" + dspName + "] Received Bid Request");
        System.out.println("URI: " + req.uri());

        try {

            String body = req.content().toString(CharsetUtil.UTF_8);

            System.out.println("\nRequest Body:");
            System.out.println(body);

            BidRequest bidRequest = JsonUtil.fromJson(body, BidRequest.class);

            System.out.println("\nBidRequest ID : " + bidRequest.id());

            CampaignRepository.TargetingContext targetingContext = extractTargetingContext(bidRequest);

            System.out.println("Genre         : " + targetingContext.genre());
            System.out.println("Rating        : " + targetingContext.rating());
            System.out.println("Language      : " + targetingContext.language());
            System.out.println("Device Make   : " + targetingContext.deviceMake());
            System.out.println("App Bundle    : " + targetingContext.appBundle());
            System.out.println("Coppa         : " + targetingContext.coppa());

            if (bidRequest.imp() == null || bidRequest.imp().isEmpty()) {
                System.out.println("No impressions found in BidRequest.");

                sendJson(ctx,
                        HttpResponseStatus.OK,
                        JsonUtil.toJson(new BidResponse(bidRequest.id(), List.of())));
                return;
            }

            System.out.println("Impression Count : " + bidRequest.imp().size());

            List<CompletableFuture<Bid>> bidFutures = new ArrayList<>();

            for (Imp imp : bidRequest.imp()) {

                System.out.println("\nProcessing Imp : " + imp.id());

                if (!supportsVideoFormat(imp.video())) {
                    System.out.println("Skipping Impression (Video Format Not Supported)");
                    continue;
                }

                double roll = random.nextDouble();

                System.out.println("Random Roll : " + roll);
                System.out.println("Fill Rate   : " + fillRate);

                if (roll > fillRate) {
                    System.out.println("Skipping Impression (Fill Rate Check Failed)");
                    continue;
                }

                System.out.println("Passed Fill Rate Check");

                bidFutures.add(
                        bidForImp(imp, targetingContext)
                );
            }

            if (bidFutures.isEmpty()) {

                System.out.println("\nNo bids generated for any impression.");

                sendJson(ctx,
                        HttpResponseStatus.OK,
                        JsonUtil.toJson(new BidResponse(bidRequest.id(), List.of())));
                return;
            }

            CompletableFuture
                    .allOf(bidFutures.toArray(new CompletableFuture[0]))
                    .whenComplete((v, ex) -> {

                        if (ex != null) {
                            System.out.println("\nError while waiting for bid futures:");
                            ex.printStackTrace();
                        }

                        List<Bid> bids = bidFutures.stream()
                                .map(f -> f.getNow(null))
                                .filter(Objects::nonNull)
                                .toList();

                        System.out.println("\nCompleted Futures : " + bidFutures.size());
                        System.out.println("Valid Bids        : " + bids.size());

                        bids.forEach(b -> {
                            System.out.println("--------------------------------");
                            System.out.println("Bid ID     : " + b.id());
                            System.out.println("Imp ID     : " + b.impid());
                            System.out.println("Price      : " + b.price());

                        });

                        BidResponse response =
                                bids.isEmpty()
                                        ? new BidResponse(bidRequest.id(), List.of())
                                        : new BidResponse(
                                        bidRequest.id(),
                                        List.of(new SeatBid(dspName, bids)));

                        System.out.println("\nSending BidResponse");
                        System.out.println(JsonUtil.toJson(response));
                        System.out.println("======================================================\n");

                        sendJson(
                                ctx,
                                HttpResponseStatus.OK,
                                JsonUtil.toJson(response));
                    });

        } catch (Exception e) {

            System.out.println("\nERROR while processing Bid Request");
            e.printStackTrace();

            sendJson(
                    ctx,
                    HttpResponseStatus.INTERNAL_SERVER_ERROR,
                    "{}");
        }
    }

    /**
     * Looks up a matching campaign in Postgres and turns it into a Bid; never throws -- a DB
     * hiccup just means no bid. Never spends budget -- selection only, spend happens in
     * handleWin.
     */
    private CompletableFuture<Bid> bidForImp(Imp imp, CampaignRepository.TargetingContext targetingContext) {

        int minDuration = imp.video() != null ? imp.video().minduration() : 5;
        int maxDuration = imp.video() != null ? imp.video().maxduration() : 30;
        double bidFloor = imp.bidfloor();

        System.out.println("Looking up campaign...");
        System.out.println("DSP          : " + dspName);
        System.out.println("Genre        : " + targetingContext.genre());
        System.out.println("Min Duration : " + minDuration);
        System.out.println("Max Duration : " + maxDuration);
        System.out.println("Bid Floor    : " + bidFloor);

        return campaignRepository
                .findCampaign(dspName, targetingContext, minDuration, maxDuration, bidFloor)
                .toCompletionStage()
                .toCompletableFuture()
                .thenApply(maybeCampaign -> {

                    if (maybeCampaign.isEmpty()) {
                        System.out.println("No matching campaign found.");
                        return null;
                    }

                    Campaign campaign = maybeCampaign.get();

                    System.out.println("Campaign Matched");
                    System.out.println("Campaign ID : " + campaign.id());
                    System.out.println("Price       : " + campaign.price());

                    return toBid(
                            imp,
                            campaign,
                            minDuration,
                            maxDuration);
                })
                .exceptionally(ex -> {

                    System.out.println("Campaign lookup failed");
                    ex.printStackTrace();

                    return null;
                });
    }

    private Bid toBid(Imp imp, Campaign campaign, int minDuration, int maxDuration) {
        int duration = Math.max(minDuration, Math.min(campaign.maxDuration(), maxDuration));
        String bidId = UUID.randomUUID().toString();
        boolean asWrapper = random.nextDouble() < wrapperRate;
        String adm = asWrapper ? buildWrapperVast(imp.id(), duration) : buildInlineVast(imp.id(), duration);
        String nurl = publicBaseUrl + "/win?bid_id=" + bidId
                + "&campaign_id=" + campaign.id()
                + "&price=" + campaign.price();
        return new Bid(bidId, imp.id(), campaign.price(), adm, duration, nurl);
    }

    private boolean supportsVideoFormat(Video video) {
        if (video == null) {
            return true;
        }
        if (video.mimes() != null && !video.mimes().isEmpty()) {
            boolean hasMp4 = video.mimes().stream()
                    .anyMatch(mime -> mime.equalsIgnoreCase("video/mp4"));
            if (!hasMp4) {
                return false;
            }
        }
        if (video.protocols() != null && !video.protocols().isEmpty()) {
            boolean hasVast3 = video.protocols().contains(3);
            if (!hasVast3) {
                return false;
            }
        }
        return true;
    }

    /**
     * Pulls every targeting-relevant field out of BidRequest.ext (populated by
     * OpenRtbBuilder.PASSTHROUGH_PARAMS from Amagi's Section 4 query params) into the context
     * CampaignRepository's SQL filters on. Amagi's other Section 4 fields (device_model, did,
     * gdpr*, us_privacy, lmt, dnt, content_id/title/series/season/episode, channel_name,
     * network_name, content_livestream, content_producer_name, iris_id/context, w/h/cb/ip/ua,
     * app_name/app_store_url) still flow through to Elasticsearch via ReconciledEvent for
     * visibility but aren't (yet) used for campaign matching -- see db/init.sql's header comment
     * for why gdpr/us_privacy/lmt/dnt specifically are out of scope for a contextual-only bidder.
     */
    private CampaignRepository.TargetingContext extractTargetingContext(BidRequest bidRequest) {
        String genre = extractExt(bidRequest, "content_genre");
        return new CampaignRepository.TargetingContext(
                genre == null ? "unknown" : genre, // "unknown" still matches 'ANY' campaigns; other fields stay null when absent
                extractExt(bidRequest, "rating"),
                extractExt(bidRequest, "language"),
                extractExt(bidRequest, "device_make"),
                extractExt(bidRequest, "app_bundle"),
                extractCoppa(bidRequest));
    }

    /** Raw string value of an ext param, or null if Amagi didn't send it (or sent it blank). */
    private String extractExt(BidRequest bidRequest, String key) {
        Object value = bidRequest.ext() != null ? bidRequest.ext().get(key) : null;
        return (value == null || value.toString().isBlank()) ? null : value.toString();
    }

    /** coppa=1 (or =true) means child-directed traffic; absent/anything else means "not flagged," same as OpenRTB regs.coppa defaulting to 0. */
    private boolean extractCoppa(BidRequest bidRequest) {
        String coppa = extractExt(bidRequest, "coppa");
        return "1".equals(coppa) || "true".equalsIgnoreCase(coppa);
    }

    /**
     * Win-notification callback -- like a real DSP, we acknowledge receipt and deduct the win
     * price from budget *here*, not when the bid was originally returned. The deduction is
     * atomic and budget-guarded (see CampaignRepository.deductBudget); if it's rejected (some
     * other concurrent win already exhausted the campaign) we log it as overdelivery instead of
     * silently dropping it, since the impression already went out to the player either way.
     */
    private void handleWin(ChannelHandlerContext ctx, FullHttpRequest req) {
        System.out.println("[" + dspName + "] win notification received: " + req.uri());
        try {
            QueryStringDecoder decoder = new QueryStringDecoder(req.uri());
            var params = decoder.parameters();
            var campaignIdList = params.get("campaign_id");
            var priceList = params.get("price");
            if (campaignIdList != null && !campaignIdList.isEmpty() && priceList != null && !priceList.isEmpty()) {
                int campaignId = Integer.parseInt(campaignIdList.get(0));
                double price = Double.parseDouble(priceList.get(0));
                campaignRepository.deductBudget(campaignId, price)
                        .onSuccess(deducted -> {
                            if (deducted) {
                                System.out.println("[" + dspName + "] budget deducted: campaign=" + campaignId + ", price=" + price);
                            } else {
                                System.out.println("[" + dspName + "] OVERDELIVERY: campaign=" + campaignId
                                        + " already exhausted its daily_budget by the time this win landed"
                                        + " -- impression served, spend not recorded, price=" + price);
                            }
                        })
                        .onFailure(ex -> System.err.println("[" + dspName + "] failed to deduct budget for campaign=" + campaignId + ": " + ex.getMessage()));
            }
        } catch (Exception e) {
            System.err.println("[" + dspName + "] error processing win budget deduction: " + e.getMessage());
        }
        sendJson(ctx, HttpResponseStatus.NO_CONTENT, "");
    }

    /**
     * Full InLine creative: all five VAST quartile events (start/firstQuartile/midpoint/
     * thirdQuartile/complete, not just start+complete), an Error URI carrying the standard
     * [ERRORCODE] macro (nothing in this POC fires it yet, but a real player would on playback
     * failure), and VideoClicks/ClickThrough so click-tracking isn't silently absent. skipoffset
     * is only set on creatives long enough to plausibly be skippable (>=10s), same rule real ad
     * servers use to decide whether to mark a creative skippable at all.
     */
    private String buildInlineVast(String impId, int duration) {
        String adServerBase = "http://" + dspName + ".mock-adserver.local";
        String durationStr = formatDuration(duration);
        String linearOpenTag = duration >= 10
                ? "          <Linear skipoffset=\"" + formatDuration(Math.min(5, duration)) + "\">\n"
                : "          <Linear>\n";

        return "<VAST version=\"3.0\">\n"
                + "  <Ad id=\"" + impId + "\">\n"
                + "    <InLine>\n"
                + "      <AdSystem>" + dspName + "</AdSystem>\n"
                + "      <AdTitle>Mock creative from " + dspName + "</AdTitle>\n"
                + "      <Impression><![CDATA[" + adServerBase + "/track/impression?imp=" + impId + "]]></Impression>\n"
                + "      <Error><![CDATA[" + adServerBase + "/track/error?imp=" + impId + "&errorcode=[ERRORCODE]]]></Error>\n"
                + "      <Creatives>\n"
                + "        <Creative>\n"
                + linearOpenTag
                + "            <Duration>" + durationStr + "</Duration>\n"
                + "            <TrackingEvents>\n"
                + "              <Tracking event=\"start\"><![CDATA[" + adServerBase + "/track/start?imp=" + impId + "]]></Tracking>\n"
                + "              <Tracking event=\"firstQuartile\"><![CDATA[" + adServerBase + "/track/firstQuartile?imp=" + impId + "]]></Tracking>\n"
                + "              <Tracking event=\"midpoint\"><![CDATA[" + adServerBase + "/track/midpoint?imp=" + impId + "]]></Tracking>\n"
                + "              <Tracking event=\"thirdQuartile\"><![CDATA[" + adServerBase + "/track/thirdQuartile?imp=" + impId + "]]></Tracking>\n"
                + "              <Tracking event=\"complete\"><![CDATA[" + adServerBase + "/track/complete?imp=" + impId + "]]></Tracking>\n"
                + "            </TrackingEvents>\n"
                + "            <VideoClicks>\n"
                + "              <ClickThrough><![CDATA[http://" + dspName + ".mock-advertiser.local/landing?imp=" + impId + "]]></ClickThrough>\n"
                + "              <ClickTracking><![CDATA[" + adServerBase + "/track/click?imp=" + impId + "]]></ClickTracking>\n"
                + "            </VideoClicks>\n"
                + "            <MediaFiles>\n"
                + "              <MediaFile delivery=\"progressive\" type=\"video/mp4\" width=\"1920\" height=\"1080\">\n"
                + "                <![CDATA[" + adServerBase + "/creative/" + impId + ".mp4]]>\n"
                + "              </MediaFile>\n"
                + "            </MediaFiles>\n"
                + "          </Linear>\n"
                + "        </Creative>\n"
                + "      </Creatives>\n"
                + "    </InLine>\n"
                + "  </Ad>\n"
                + "</VAST>\n";
    }

    /**
     * Wrapper creative: no Duration/MediaFiles/Impression of its own (per spec, those live at
     * the InLine end of the chain) -- just an AdSystem, an Error URI, and a VASTAdTagURI pointing
     * back at this same DSP's own /vast_wrapper resolver, which returns the real InLine document
     * built by buildInlineVast(). Only emitted when WRAPPER_RATE > 0; mock-ssp/mock-player don't
     * chase this yet (see README's known simplification), so this exists to give wrapper-chasing
     * something real to resolve against once that's added, not to change today's default flow.
     */
    private String buildWrapperVast(String impId, int duration) {
        String adServerBase = "http://" + dspName + ".mock-adserver.local";
        String vastAdTagUri = publicBaseUrl + "/vast_wrapper?imp=" + impId + "&dur=" + duration;

        return "<VAST version=\"3.0\">\n"
                + "  <Ad id=\"" + impId + "\">\n"
                + "    <Wrapper>\n"
                + "      <AdSystem>" + dspName + "</AdSystem>\n"
                + "      <VASTAdTagURI><![CDATA[" + vastAdTagUri + "]]></VASTAdTagURI>\n"
                + "      <Error><![CDATA[" + adServerBase + "/track/error?imp=" + impId + "&errorcode=[ERRORCODE]]]></Error>\n"
                + "      <Impression><![CDATA[" + adServerBase + "/track/impression?imp=" + impId + "]]></Impression>\n"
                + "      <Creatives>\n"
                + "        <Creative>\n"
                + "          <Linear/>\n"
                + "        </Creative>\n"
                + "      </Creatives>\n"
                + "    </Wrapper>\n"
                + "  </Ad>\n"
                + "</VAST>\n";
    }

    /** What a wrapper-chaser (or a curious tester) resolves VASTAdTagURI against -- the same InLine document buildInlineVast would have returned directly. */
    private void handleVastWrapper(ChannelHandlerContext ctx, FullHttpRequest req) {
        QueryStringDecoder decoder = new QueryStringDecoder(req.uri());
        var params = decoder.parameters();
        String impId = firstOrDefault(params.get("imp"), "unknown");
        int duration = parseIntSafe(firstOrDefault(params.get("dur"), "15"), 15);
        sendXml(ctx, HttpResponseStatus.OK, buildInlineVast(impId, duration));
    }

    private static String firstOrDefault(List<String> values, String def) {
        return (values == null || values.isEmpty()) ? def : values.get(0);
    }

    private static int parseIntSafe(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String formatDuration(int totalSeconds) {
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return String.format("00:%02d:%02d", minutes, seconds);
    }

    private void sendJson(ChannelHandlerContext ctx, HttpResponseStatus status, String json) {
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status,
                Unpooled.copiedBuffer(json, CharsetUtil.UTF_8));
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/json; charset=UTF-8");
        response.headers().set(HttpHeaderNames.CONTENT_LENGTH, response.content().readableBytes());
        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
    }

    private void sendXml(ChannelHandlerContext ctx, HttpResponseStatus status, String xml) {
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status,
                Unpooled.copiedBuffer(xml, CharsetUtil.UTF_8));
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/xml; charset=UTF-8");
        response.headers().set(HttpHeaderNames.CONTENT_LENGTH, response.content().readableBytes());
        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
    }
}
