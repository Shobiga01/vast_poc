package com.adtech.poc.ssp;

import com.adtech.poc.common.model.openrtb.Bid;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;


public final class PodAllocator {

    public record CandidateBid(String dspEndpoint, Bid bid, int durationSeconds) {}

    public record Allocation(List<CandidateBid> winners, List<CandidateBid> allBids) {}

    public static Allocation allocate(List<CandidateBid> candidates, int podMaxDuration, int podAdSlots) {
        List<CandidateBid> sorted = new ArrayList<>(candidates);
        sorted.sort((a, b) -> Double.compare(b.bid().price(), a.bid().price()));

        List<CandidateBid> winners = new ArrayList<>();
        Set<String> filledImps = new HashSet<>();
        int totalDuration = 0;

        for (CandidateBid c : sorted) {
            if (winners.size() >= podAdSlots) break;
            if (filledImps.contains(c.bid().impid())) continue; // one winner per slot
            if (totalDuration + c.durationSeconds() > podMaxDuration) continue;

            winners.add(c);
            filledImps.add(c.bid().impid());
            totalDuration += c.durationSeconds();
        }

        return new Allocation(winners, sorted);
    }

    private PodAllocator() {}
}
