package com.adtech.poc.dsp;

import io.vertx.core.Future;
import io.vertx.pgclient.PgPool;
import io.vertx.sqlclient.Row;
import io.vertx.sqlclient.RowSet;
import io.vertx.sqlclient.Tuple;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;


public final class CampaignRepository {

    private static final String CANDIDATE_SQL = """
            SELECT id, dsp_name, genre, min_duration, max_duration, price, daily_budget, spent_today,
                   device_makes, languages, allowed_ratings, blocked_app_bundles, coppa_safe
            FROM campaigns
            WHERE dsp_name = $1
              AND active
              AND min_duration <= $3
              AND max_duration >= $2
              AND (genre = $4 OR genre = 'ANY')
              AND spent_today < daily_budget
              AND price >= $5
              AND (device_makes IS NULL OR $6 = ANY(device_makes))
              AND (languages IS NULL OR $7 = ANY(languages))
              AND (allowed_ratings IS NULL OR $8 = ANY(allowed_ratings))
              AND (blocked_app_bundles IS NULL OR $9::text IS NULL OR NOT ($9::text = ANY(blocked_app_bundles)))
              AND (NOT $10 OR coppa_safe)
            ORDER BY (genre = 'ANY') ASC, price DESC
            LIMIT 5
            """;

    /**
     * Guarded, atomic budget deduction -- only applied on an actual win, never on a bare bid.
     * The WHERE clause is the overspend guard: if another concurrent win already pushed
     * spent_today past daily_budget, this returns 0 rows instead of driving the campaign
     * negative-remaining.
     */
    private static final String DEDUCT_SQL = """
            UPDATE campaigns
            SET spent_today = spent_today + $1
            WHERE id = $2 AND spent_today + $1 <= daily_budget
            RETURNING id
            """;

    private final PgPool pool;

    public CampaignRepository(PgPool pool) {
        this.pool = pool;
    }

    /**
     * Finds the best-fit active campaign for this DSP/genre/duration/targeting with budget
     * remaining and a price that clears the imp's bid floor. Doesn't touch spend -- that only
     * happens on win, via {@link #deductBudget}.
     */
    public Future<Optional<Campaign>> findCampaign(String dspName, TargetingContext ctx, int minDuration,
                                                     int maxDuration, double bidFloor) {
        return pool.preparedQuery(CANDIDATE_SQL)
                .execute(Tuple.of(dspName, minDuration, maxDuration, ctx.genre(), bidFloor,
                        ctx.deviceMake(), ctx.language(), ctx.rating(), ctx.appBundle(), ctx.coppa()))
                .map(rows -> toCampaigns(rows).stream().findFirst());
    }

    /**
     * Deducts the win price from the campaign's budget. Called from the DSP's /win handler only
     * -- i.e. once per pod slot actually awarded, not once per bid returned. Returns whether the
     * deduction actually landed (false means the budget guard rejected it -- log this as
     * overdelivery, the impression already served but the spend didn't get recorded).
     */
    public Future<Boolean> deductBudget(int campaignId, double price) {
        return pool.preparedQuery(DEDUCT_SQL)
                .execute(Tuple.of(price, campaignId))
                .map(rows -> rows.rowCount() > 0);
    }

    private List<Campaign> toCampaigns(RowSet<Row> rows) {
        List<Campaign> campaigns = new ArrayList<>();
        for (Row row : rows) {
            campaigns.add(new Campaign(
                    row.getInteger("id"),
                    row.getString("dsp_name"),
                    row.getString("genre"),
                    row.getInteger("min_duration"),
                    row.getInteger("max_duration"),
                    row.getBigDecimal("price").doubleValue(),
                    row.getBigDecimal("daily_budget").doubleValue(),
                    row.getBigDecimal("spent_today").doubleValue(),
                    toList(row.getArrayOfStrings("device_makes")),
                    toList(row.getArrayOfStrings("languages")),
                    toList(row.getArrayOfStrings("allowed_ratings")),
                    toList(row.getArrayOfStrings("blocked_app_bundles")),
                    Boolean.TRUE.equals(row.getBoolean("coppa_safe"))));
        }
        return campaigns;
    }

    private static List<String> toList(String[] arr) {
        return arr == null ? List.of() : List.of(arr);
    }

    /**
     * Targeting signals pulled from Amagi's Section 4 params (see OpenRtbBuilder.PASSTHROUGH_PARAMS
     * and DspHandler's extract* helpers). Any field may be null/false when Amagi didn't send it --
     * the SQL in CANDIDATE_SQL treats that as "can't confirm a match," which only affects campaigns
     * that are themselves targeted on that dimension (see class javadoc).
     */
    public record TargetingContext(String genre, String rating, String language, String deviceMake,
                                    String appBundle, boolean coppa) {}
}
