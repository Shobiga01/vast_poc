package com.adtech.poc.dsp;

import com.adtech.poc.common.nettyserver.NettyServerRunner;
import io.vertx.core.Vertx;
import io.vertx.pgclient.PgConnectOptions;
import io.vertx.pgclient.PgPool;
import io.vertx.sqlclient.PoolOptions;

public class DspServer {
    public static void main(String[] args) throws InterruptedException {
        int port = Integer.parseInt(System.getenv().getOrDefault("DSP_PORT", "8081"));
        String dspName = System.getenv().getOrDefault("DSP_NAME", "generic-dsp");
        double fillRate = Double.parseDouble(System.getenv().getOrDefault("FILL_RATE", "0.7"));
       
        String publicBaseUrl = System.getenv().getOrDefault("DSP_PUBLIC_URL", "http://localhost:" + port);
        
        double wrapperRate = Double.parseDouble(System.getenv().getOrDefault("WRAPPER_RATE", "0.0"));


        String pgHost = System.getenv().getOrDefault("PG_HOST", "localhost");
        int pgPort = Integer.parseInt(System.getenv().getOrDefault("PG_PORT", "5432"));
        String pgDatabase = System.getenv().getOrDefault("PG_DATABASE", "adtech_poc");
        String pgUser = System.getenv().getOrDefault("PG_USER", "adtech");
        String pgPassword = System.getenv().getOrDefault("PG_PASSWORD", "adtech");

        Vertx vertx = Vertx.vertx();
        PgConnectOptions connectOptions = new PgConnectOptions()
                .setHost(pgHost)
                .setPort(pgPort)
                .setDatabase(pgDatabase)
                .setUser(pgUser)
                .setPassword(pgPassword);
        System.out.println("========== PostgreSQL Configuration ==========");
        System.out.println("PG_HOST     = " + pgHost);
        System.out.println("PG_PORT     = " + pgPort);
        System.out.println("PG_DATABASE = " + pgDatabase);
        System.out.println("PG_USER     = " + pgUser);
        System.out.println("PG_PASSWORD = " + pgPassword);
        System.out.println("=============================================");
        PgPool pool = PgPool.pool(vertx, connectOptions, new PoolOptions().setMaxSize(5));
        CampaignRepository campaignRepository = new CampaignRepository(pool);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            pool.close();
            vertx.close();
        }));

        NettyServerRunner.run(
                "Mock DSP [" + dspName + "] (fillRate=" + fillRate + ", wrapperRate=" + wrapperRate
                        + ", campaigns from " + pgHost + ":" + pgPort + "/" + pgDatabase + ")",
                port, () -> new DspHandler(dspName, fillRate, wrapperRate, publicBaseUrl, campaignRepository));

    }
}
