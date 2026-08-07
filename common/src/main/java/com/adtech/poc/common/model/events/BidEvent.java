package com.adtech.poc.common.model.events;


public record BidEvent(String requestId, String publisherId, String dspName, String impId, double price, boolean won,
                        long latencyMs, long timestamp, boolean winNotified) {}
