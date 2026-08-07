package com.adtech.poc.common.model.openrtb;

import java.util.List;

public record BidResponse(String id, List<SeatBid> seatbid) {}
