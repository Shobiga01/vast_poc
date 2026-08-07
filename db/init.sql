
CREATE TABLE IF NOT EXISTS campaigns (
    id                   SERIAL PRIMARY KEY,
    dsp_name             TEXT NOT NULL,
    genre                TEXT NOT NULL,
    min_duration         INT NOT NULL,
    max_duration         INT NOT NULL,
    price                NUMERIC(10,2) NOT NULL,
    daily_budget         NUMERIC(12,2) NOT NULL,
    spent_today          NUMERIC(12,2) NOT NULL DEFAULT 0,
    active               BOOLEAN NOT NULL DEFAULT TRUE,
    -- Targeting (all NULL by default = untargeted on that dimension = matches everything)
    device_makes         TEXT[],          -- e.g. '{Roku,Amazon}' -- only bid on these device_make values
    languages             TEXT[],          -- e.g. '{en}' -- only bid on these content language values
    allowed_ratings       TEXT[],          -- e.g. '{TV-14,TV-MA}' -- only bid on these content rating values
    blocked_app_bundles   TEXT[],          -- e.g. '{com.example.competitor}' -- never bid into these app_bundle values
    coppa_safe            BOOLEAN NOT NULL DEFAULT FALSE  -- must be TRUE to bid when Amagi sends coppa=1
);

CREATE INDEX IF NOT EXISTS idx_campaigns_dsp_genre ON campaigns (dsp_name, genre) WHERE active;

-- dv360-mock: mid price band, broad genre coverage (matches README's FILL_RATE=0.8, MIN/MAX_PRICE=3-6)
INSERT INTO campaigns (dsp_name, genre, min_duration, max_duration, price, daily_budget, device_makes, blocked_app_bundles) VALUES
    ('dv360-mock', 'Sports',  5, 30, 5.50, 500.00, '{Roku,Amazon,Apple}', NULL),
    ('dv360-mock', 'News',    5, 30, 4.00, 500.00, NULL, '{com.example.competitor.news}'),
    ('dv360-mock', 'Comedy',  5, 30, 4.75, 500.00, NULL, NULL),
    ('dv360-mock', 'Drama',   5, 60, 5.25, 500.00, NULL, NULL),
    ('dv360-mock', 'ANY',     5, 30, 3.50, 300.00, NULL, NULL);

-- amazon-mock: higher price band, narrower genre targeting (matches README's FILL_RATE=0.5, MIN/MAX_PRICE=5-9)
INSERT INTO campaigns (dsp_name, genre, min_duration, max_duration, price, daily_budget, languages, coppa_safe) VALUES
    ('amazon-mock', 'Sports', 5, 30, 8.50, 400.00, NULL, FALSE),
    ('amazon-mock', 'Drama',  5, 60, 7.75, 400.00, '{en}', FALSE),
    ('amazon-mock', 'Kids',   5, 30, 6.50, 400.00, NULL, TRUE),   -- child-directed-safe creative, can bid coppa=1 traffic
    ('amazon-mock', 'ANY',    5, 30, 5.50, 250.00, NULL, FALSE);

-- beeswax-mock: low price band, wide genre coverage + biggest daily budget (matches README's FILL_RATE=0.9, MIN/MAX_PRICE=1-3)
INSERT INTO campaigns (dsp_name, genre, min_duration, max_duration, price, daily_budget, allowed_ratings, coppa_safe) VALUES
    ('beeswax-mock', 'Sports',  5, 30, 2.75, 800.00, NULL, FALSE),
    ('beeswax-mock', 'News',    5, 30, 1.50, 800.00, NULL, FALSE),
    ('beeswax-mock', 'Comedy',  5, 30, 2.25, 800.00, NULL, FALSE),
    ('beeswax-mock', 'Reality', 5, 30, 1.90, 800.00, '{TV-14,TV-MA}', FALSE),  -- adult-skewing brand, rating-gated
    ('beeswax-mock', 'Kids',    5, 30, 2.00, 800.00, NULL, TRUE),               -- child-directed-safe creative, can bid coppa=1 traffic
    ('beeswax-mock', 'ANY',     5, 30, 1.25, 600.00, NULL, FALSE);
