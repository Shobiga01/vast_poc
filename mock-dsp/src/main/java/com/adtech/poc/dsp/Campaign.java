package com.adtech.poc.dsp;

import java.util.List;


public record Campaign(int id, String dspName, String genre, int minDuration, int maxDuration,
                        double price, double dailyBudget, double spentToday,
                        List<String> deviceMakes, List<String> languages, List<String> allowedRatings,
                        List<String> blockedAppBundles, boolean coppaSafe) {}
