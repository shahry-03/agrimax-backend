package com.agrimax.catalog.service;

import com.agrimax.catalog.dto.LivePriceQuote;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches live agricultural commodity rates and Pakistan market prices from
 * verified public sources (open.er-api FX + CBOT/ICE futures, UN WFP Pakistan
 * HDX market survey, and Lahore Sabzi Mandi daily rate cards) without keeping
 * DB connections open during HTTP I/O.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiveMarketPriceSyncService {

    public record SyncResult(int syncedCount, Instant lastSyncedAt, boolean fromCache, boolean running) {}

    private static final ZoneId PK_ZONE = ZoneId.of("Asia/Karachi");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REFRESH_COOLDOWN = Duration.ofMinutes(5);
    private static final String USER_AGENT = "Mozilla/5.0 (compatible; AgriMaxBot/1.0)";

    private static final String FX_URL = "https://open.er-api.com/v6/latest/USD";
    private static final String YAHOO_CHART_TEMPLATE = "https://query1.finance.yahoo.com/v8/finance/chart/%s?interval=1d&range=5d";
    private static final String WFP_PACKAGE_URL = "https://data.humdata.org/api/3/action/package_show?id=wfp-food-prices-for-pakistan";
    private static final String SABZI_VEG_URL = "https://supersabzimandi.com/vegetables.html";
    private static final String SABZI_FRUIT_URL = "https://supersabzimandi.com/fruits.html";

    // Unit conversion constants from futures quotation units to AgriMax units (kg / ton)
    private static final BigDecimal KG_PER_WHEAT_OR_SOY_BUSHEL = new BigDecimal("27.2155");
    private static final BigDecimal KG_PER_CORN_BUSHEL = new BigDecimal("25.4012");
    private static final BigDecimal KG_PER_CWT = new BigDecimal("45.3592");
    private static final BigDecimal KG_PER_LB = new BigDecimal("0.453592");
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private static final Pattern RATE_CARD_PATTERN = Pattern.compile(
            "<h3[^>]*class=\"[^\"]*rate-card-title[^\"]*\"[^>]*>([^<]+)</h3>.*?"
                    + "<div[^>]*class=\"[^\"]*price-value[^\"]*\"[^>]*>.*?"
                    + "Rs\\.?(?:\\s|<[^>]+>)*([0-9,]+(?:\\.[0-9]+)?)\\s*(?:-|to|–)\\s*([0-9,]+(?:\\.[0-9]+)?)(?:\\s|<[^>]+>)*</div>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
    );

    private final CropService cropService;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final AtomicBoolean syncing = new AtomicBoolean(false);
    private final AtomicReference<Instant> lastSyncAt = new AtomicReference<>();

    @Value("${agrimax.market.sync-enabled:true}")
    private boolean syncEnabled = true;

    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!syncEnabled) {
            log.info("Live market price sync disabled by configuration");
            return;
        }
        try {
            syncAllPrices();
        } catch (Exception e) {
            log.warn("Initial live market price sync failed cleanly: {}", e.getMessage());
        }
    }

    @Scheduled(
            fixedDelayString = "${agrimax.market.sync-interval-ms:1800000}",
            initialDelayString = "${agrimax.market.initial-delay-ms:1800000}"
    )
    public void scheduledSync() {
        if (!syncEnabled) return;
        try {
            syncAllPrices();
        } catch (Exception e) {
            log.warn("Scheduled live market price sync failed cleanly: {}", e.getMessage());
        }
    }

    public SyncResult syncIfStale() {
        Instant last = lastSyncAt.get();
        if (last != null && Duration.between(last, Instant.now()).compareTo(REFRESH_COOLDOWN) < 0) {
            return new SyncResult(0, last, true, syncing.get());
        }
        return syncAllPrices();
    }

    public SyncResult syncAllPrices() {
        if (!syncing.compareAndSet(false, true)) {
            return new SyncResult(0, lastSyncAt.get(), true, true);
        }

        int synced = 0;
        try {
            Map<String, LivePriceQuote> quotes = new LinkedHashMap<>();

            // 1. Official UN WFP Pakistan Survey (Wheat, Rice, Chickpea, Lentil)
            try {
                quotes.putAll(fetchWfpPakistanQuotes());
            } catch (Exception e) {
                log.warn("[MarketSync] WFP Pakistan fetch failed: {}", e.getMessage());
            }

            // 2. Live FX + Global Commodity Futures (Corn, Cotton, Sugarcane, Mustard; fallback Wheat/Rice)
            try {
                Map<String, LivePriceQuote> futuresQuotes = fetchFuturesQuotes();
                for (Map.Entry<String, LivePriceQuote> entry : futuresQuotes.entrySet()) {
                    // Prefer local Pakistan survey for Wheat/Rice when available
                    quotes.putIfAbsent(entry.getKey(), entry.getValue());
                }
            } catch (Exception e) {
                log.warn("[MarketSync] Commodity futures fetch failed: {}", e.getMessage());
            }

            // 3. Live Lahore Sabzi Mandi (Potato, Onion, Tomato, Mango)
            try {
                quotes.putAll(fetchSabziMandiQuotes());
            } catch (Exception e) {
                log.warn("[MarketSync] Lahore Sabzi Mandi fetch failed: {}", e.getMessage());
            }

            // Persist per crop in short independent transactions (no HTTP while holding DB connection)
            for (Map.Entry<String, LivePriceQuote> entry : quotes.entrySet()) {
                try {
                    if (cropService.upsertLivePrice(entry.getKey(), entry.getValue()).isPresent()) {
                        synced++;
                    }
                } catch (Exception e) {
                    log.warn("[MarketSync] Failed to upsert live price for {}: {}", entry.getKey(), e.getMessage());
                }
            }

            if (synced > 0) {
                lastSyncAt.set(Instant.now());
            }
            log.info("✅ Live market price sync complete: {}/{} crops updated (sources fetched={})",
                    synced, quotes.size(), quotes.size());
            return new SyncResult(synced, lastSyncAt.get(), false, false);
        } finally {
            syncing.set(false);
        }
    }

    public Instant getLastSyncedAt() {
        return lastSyncAt.get();
    }

    // ═══════════════════════════════════════════════════════
    // PROVIDER A: Live USD->PKR FX + CBOT/ICE Futures
    // ═══════════════════════════════════════════════════════

    private Map<String, LivePriceQuote> fetchFuturesQuotes() throws Exception {
        String fxBody = fetchBody(FX_URL);
        BigDecimal usdToPkr = parseUsdToPkr(fxBody);
        Map<String, LivePriceQuote> result = new LinkedHashMap<>();

        // Corn (CBOT ZC=F: USc/bushel, 1 bu = 25.4012 kg)
        fetchYahooQuote("ZC=F", usdToPkr,
                BigDecimal.ONE.divide(KG_PER_CORN_BUSHEL, 8, RoundingMode.HALF_UP),
                ONE_HUNDRED, "CBOT Global · Live FX", "CBOT_LIVE_FX")
                .ifPresent(q -> result.put("Corn", q));

        // Cotton (ICE CT=F: USc/lb, 1 lb = 0.453592 kg)
        fetchYahooQuote("CT=F", usdToPkr,
                BigDecimal.ONE.divide(KG_PER_LB, 8, RoundingMode.HALF_UP),
                ONE_HUNDRED, "ICE Cotton #2 · Live FX", "ICE_LIVE_FX")
                .ifPresent(q -> result.put("Cotton", q));

        // Sugarcane (ICE Sugar #11 SB=F: USc/lb sugar equivalent @ 10% cane sugar recovery per ton)
        BigDecimal caneMultiplier = new BigDecimal("1000")
                .divide(KG_PER_LB, 8, RoundingMode.HALF_UP)
                .multiply(new BigDecimal("0.10"));
        fetchYahooQuote("SB=F", usdToPkr,
                caneMultiplier,
                ONE_HUNDRED, "ICE Sugar #11 · Live FX", "ICE_LIVE_FX")
                .ifPresent(q -> result.put("Sugarcane", q));

        // Mustard / Oilseed benchmark (CBOT ZS=F: USc/bushel, 1 bu = 27.2155 kg)
        fetchYahooQuote("ZS=F", usdToPkr,
                BigDecimal.ONE.divide(KG_PER_WHEAT_OR_SOY_BUSHEL, 8, RoundingMode.HALF_UP),
                ONE_HUNDRED, "CBOT Oilseed · Live FX", "CBOT_LIVE_FX")
                .ifPresent(q -> result.put("Mustard", q));

        // Fallbacks for Wheat & Rice if WFP Pakistan is temporarily unreachable
        fetchYahooQuote("ZW=F", usdToPkr,
                BigDecimal.ONE.divide(KG_PER_WHEAT_OR_SOY_BUSHEL, 8, RoundingMode.HALF_UP),
                ONE_HUNDRED, "CBOT Wheat · Live FX", "CBOT_LIVE_FX")
                .ifPresent(q -> result.put("Wheat", q));

        fetchYahooQuote("ZR=F", usdToPkr,
                BigDecimal.ONE.divide(KG_PER_CWT, 8, RoundingMode.HALF_UP),
                BigDecimal.ONE, "CBOT Rough Rice · Live FX", "CBOT_LIVE_FX")
                .ifPresent(q -> result.put("Rice", q));

        return result;
    }

    BigDecimal parseUsdToPkr(String fxJson) throws Exception {
        JsonNode root = objectMapper.readTree(fxJson);
        BigDecimal rate = root.path("rates").path("PKR").decimalValue();
        if (rate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("Invalid USD->PKR rate returned");
        }
        return rate;
    }

    private Optional<LivePriceQuote> fetchYahooQuote(
            String symbol,
            BigDecimal usdToPkr,
            BigDecimal unitMultiplier,
            BigDecimal centsDivisor,
            String marketName,
            String source) {
        try {
            String json = fetchBody(String.format(YAHOO_CHART_TEMPLATE, symbol));
            return Optional.of(parseYahooQuote(json, usdToPkr, unitMultiplier, centsDivisor, marketName, source));
        } catch (Exception e) {
            log.warn("[MarketSync] Yahoo Finance quote {} failed: {}", symbol, e.getMessage());
            return Optional.empty();
        }
    }

    LivePriceQuote parseYahooQuote(
            String json,
            BigDecimal usdToPkr,
            BigDecimal unitMultiplier,
            BigDecimal centsDivisor,
            String marketName,
            String source) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        JsonNode meta = root.path("chart").path("result").path(0).path("meta");
        if (meta.isMissingNode()) {
            throw new IllegalStateException("Missing chart meta");
        }

        double priceVal = meta.path("regularMarketPrice").asDouble(0);
        if (priceVal <= 0) {
            throw new IllegalStateException("Missing positive regularMarketPrice");
        }

        double lowVal = meta.path("regularMarketDayLow").asDouble(0);
        double highVal = meta.path("regularMarketDayHigh").asDouble(0);
        if (lowVal <= 0) lowVal = priceVal;
        if (highVal <= 0) highVal = priceVal;

        BigDecimal avgPkr = toPkrPerUnit(BigDecimal.valueOf(priceVal), usdToPkr, unitMultiplier, centsDivisor);
        BigDecimal lowPkr = toPkrPerUnit(BigDecimal.valueOf(lowVal), usdToPkr, unitMultiplier, centsDivisor);
        BigDecimal highPkr = toPkrPerUnit(BigDecimal.valueOf(highVal), usdToPkr, unitMultiplier, centsDivisor);

        BigDecimal minPkr = lowPkr.min(avgPkr);
        BigDecimal maxPkr = highPkr.max(avgPkr);

        BigDecimal changePct = BigDecimal.ZERO;
        double prevClose = meta.path("chartPreviousClose").asDouble(0);
        if (prevClose <= 0) {
            prevClose = meta.path("previousClose").asDouble(0);
        }
        if (prevClose > 0) {
            changePct = BigDecimal.valueOf(((priceVal - prevClose) / prevClose) * 100.0)
                    .setScale(2, RoundingMode.HALF_UP);
        }

        long marketEpoch = meta.path("regularMarketTime").asLong(0);
        LocalDate priceDate = marketEpoch > 0
                ? Instant.ofEpochSecond(marketEpoch).atZone(PK_ZONE).toLocalDate()
                : LocalDate.now(PK_ZONE);

        return new LivePriceQuote(marketName, minPkr, maxPkr, avgPkr, changePct, source, priceDate);
    }

    private BigDecimal toPkrPerUnit(
            BigDecimal rawQuote,
            BigDecimal usdToPkr,
            BigDecimal unitMultiplier,
            BigDecimal centsDivisor) {
        return rawQuote
                .divide(centsDivisor, 8, RoundingMode.HALF_UP)
                .multiply(unitMultiplier)
                .multiply(usdToPkr)
                .setScale(2, RoundingMode.HALF_UP);
    }

    // ═══════════════════════════════════════════════════════
    // PROVIDER B: UN WFP Pakistan Market Survey (HDX)
    // ═══════════════════════════════════════════════════════

    private Map<String, LivePriceQuote> fetchWfpPakistanQuotes() throws Exception {
        String pkgJson = fetchBody(WFP_PACKAGE_URL);
        String csvUrl = resolveWfpCsvUrl(pkgJson);
        String csvBody = fetchBody(csvUrl);
        try (BufferedReader reader = new BufferedReader(new StringReader(csvBody))) {
            return parseWfpCsv(reader);
        }
    }

    String resolveWfpCsvUrl(String packageShowJson) throws Exception {
        JsonNode root = objectMapper.readTree(packageShowJson);
        JsonNode resources = root.path("result").path("resources");
        if (resources.isArray()) {
            for (JsonNode res : resources) {
                String url = res.path("url").asText("");
                String name = res.path("name").asText("").toLowerCase(Locale.ROOT);
                String format = res.path("format").asText("");
                if ("CSV".equalsIgnoreCase(format) && (url.contains("wfp_food_prices_pak") || name.contains("food prices"))) {
                    return url;
                }
            }
        }
        throw new IllegalStateException("Could not find wfp_food_prices_pak.csv resource in HDX metadata");
    }

    Map<String, LivePriceQuote> parseWfpCsv(BufferedReader reader) throws Exception {
        String headerLine = reader.readLine();
        if (headerLine == null) {
            return Map.of();
        }

        List<String> headers = parseCsvLine(headerLine);
        int dateIdx = headers.indexOf("date");
        int marketIdx = headers.indexOf("market");
        int commodityIdx = headers.indexOf("commodity");
        int unitIdx = headers.indexOf("unit");
        int currencyIdx = headers.indexOf("currency");
        int priceIdx = headers.indexOf("price");

        if (dateIdx < 0 || marketIdx < 0 || commodityIdx < 0 || priceIdx < 0) {
            throw new IllegalStateException("Unexpected WFP CSV header format");
        }

        record MarketSample(String market, BigDecimal price) {}

        Map<String, TreeMap<LocalDate, List<MarketSample>>> series = new LinkedHashMap<>();
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isBlank()) continue;
            List<String> cols = parseCsvLine(line);
            int maxNeeded = Math.max(priceIdx, Math.max(dateIdx, Math.max(marketIdx, commodityIdx)));
            if (cols.size() <= maxNeeded) continue;

            if (currencyIdx >= 0 && cols.size() > currencyIdx && !"PKR".equalsIgnoreCase(cols.get(currencyIdx).trim())) {
                continue;
            }
            if (unitIdx >= 0 && cols.size() > unitIdx && !"KG".equalsIgnoreCase(cols.get(unitIdx).trim())) {
                continue;
            }

            String mappedCrop = mapWfpCommodity(cols.get(commodityIdx));
            if (mappedCrop == null) continue;

            try {
                LocalDate date = LocalDate.parse(cols.get(dateIdx).trim());
                BigDecimal price = new BigDecimal(cols.get(priceIdx).trim());
                if (price.compareTo(BigDecimal.ZERO) <= 0) continue;
                String market = cols.get(marketIdx).trim();

                series.computeIfAbsent(mappedCrop, k -> new TreeMap<>())
                        .computeIfAbsent(date, d -> new ArrayList<>())
                        .add(new MarketSample(market, price));
            } catch (Exception ignored) {
                // Skip malformed or header-comment rows (#date+...)
            }
        }

        Map<String, LivePriceQuote> out = new LinkedHashMap<>();
        for (Map.Entry<String, TreeMap<LocalDate, List<MarketSample>>> entry : series.entrySet()) {
            TreeMap<LocalDate, List<MarketSample>> byDate = entry.getValue();
            if (byDate.isEmpty()) continue;

            LocalDate latestDate = byDate.lastKey();
            List<MarketSample> latestSamples = byDate.get(latestDate);
            if (latestSamples.isEmpty()) continue;

            BigDecimal min = latestSamples.get(0).price();
            BigDecimal max = latestSamples.get(0).price();
            BigDecimal sum = BigDecimal.ZERO;
            Set<String> markets = new LinkedHashSet<>();

            for (MarketSample s : latestSamples) {
                if (s.price().compareTo(min) < 0) min = s.price();
                if (s.price().compareTo(max) > 0) max = s.price();
                sum = sum.add(s.price());
                if (!s.market().isBlank() && markets.size() < 3) {
                    markets.add(s.market());
                }
            }

            BigDecimal avg = sum.divide(BigDecimal.valueOf(latestSamples.size()), 2, RoundingMode.HALF_UP);
            BigDecimal minRounded = min.setScale(2, RoundingMode.HALF_UP);
            BigDecimal maxRounded = max.setScale(2, RoundingMode.HALF_UP);

            BigDecimal changePct = BigDecimal.ZERO;
            LocalDate prevDate = byDate.lowerKey(latestDate);
            if (prevDate != null) {
                List<MarketSample> prevSamples = byDate.get(prevDate);
                if (prevSamples != null && !prevSamples.isEmpty()) {
                    BigDecimal prevSum = BigDecimal.ZERO;
                    for (MarketSample s : prevSamples) {
                        prevSum = prevSum.add(s.price());
                    }
                    BigDecimal prevAvg = prevSum.divide(BigDecimal.valueOf(prevSamples.size()), 6, RoundingMode.HALF_UP);
                    if (prevAvg.compareTo(BigDecimal.ZERO) > 0) {
                        changePct = avg.subtract(prevAvg)
                                .divide(prevAvg, 6, RoundingMode.HALF_UP)
                                .multiply(ONE_HUNDRED)
                                .setScale(2, RoundingMode.HALF_UP);
                    }
                }
            }

            String marketLabel = markets.isEmpty()
                    ? "Pakistan Mandis"
                    : "Pakistan Mandis (" + String.join("/", markets) + ")";

            out.put(entry.getKey(), new LivePriceQuote(
                    marketLabel, minRounded, maxRounded, avg, changePct, "WFP_PAKISTAN", latestDate));
        }

        return out;
    }

    private String mapWfpCommodity(String raw) {
        if (raw == null) return null;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "wheat" -> "Wheat";
            case "rice (basmati, broken)" -> "Rice";
            case "lentils (gram)" -> "Chickpea";
            case "lentils (masur)" -> "Lentil";
            default -> null;
        };
    }

    static List<String> parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields;
    }

    // ═══════════════════════════════════════════════════════
    // PROVIDER C: Live Lahore Sabzi & Fruit Mandi
    // ═══════════════════════════════════════════════════════

    private Map<String, LivePriceQuote> fetchSabziMandiQuotes() throws Exception {
        LocalDate today = LocalDate.now(PK_ZONE);
        Map<String, LivePriceQuote> quotes = new LinkedHashMap<>();

        try {
            String vegHtml = fetchBody(SABZI_VEG_URL);
            quotes.putAll(parseSabziMandiHtml(vegHtml, "Lahore Sabzi Mandi", today));
        } catch (Exception e) {
            log.warn("[MarketSync] Sabzi Mandi vegetables fetch failed: {}", e.getMessage());
        }

        try {
            String fruitHtml = fetchBody(SABZI_FRUIT_URL);
            quotes.putAll(parseSabziMandiHtml(fruitHtml, "Lahore Fruit Mandi", today));
        } catch (Exception e) {
            log.warn("[MarketSync] Sabzi Mandi fruits fetch failed: {}", e.getMessage());
        }

        return quotes;
    }

    Map<String, LivePriceQuote> parseSabziMandiHtml(String html, String defaultMarket, LocalDate priceDate) {
        Map<String, LivePriceQuote> result = new LinkedHashMap<>();
        if (html == null || html.isBlank()) {
            return result;
        }

        Matcher matcher = RATE_CARD_PATTERN.matcher(html);
        while (matcher.find()) {
            String title = matcher.group(1).trim().toLowerCase(Locale.ROOT);
            String targetCrop = mapSabziTitleToCrop(title);
            if (targetCrop == null) continue;

            // Prefer primary Pakistani staples (White Potato, Red Onion, Red Tomato) over secondary varieties
            boolean isPrimaryVariety = title.equals("white potato")
                    || title.equals("red onion")
                    || title.equals("red tomato")
                    || title.equals("mango");
            if (!isPrimaryVariety && result.containsKey(targetCrop)) {
                continue;
            }

            try {
                BigDecimal min = new BigDecimal(matcher.group(2).replace(",", "")).setScale(2, RoundingMode.HALF_UP);
                BigDecimal max = new BigDecimal(matcher.group(3).replace(",", "")).setScale(2, RoundingMode.HALF_UP);
                if (min.compareTo(BigDecimal.ZERO) <= 0 || max.compareTo(BigDecimal.ZERO) <= 0) continue;
                if (max.compareTo(min) < 0) {
                    BigDecimal tmp = min;
                    min = max;
                    max = tmp;
                }
                BigDecimal avg = min.add(max).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);

                result.put(targetCrop, new LivePriceQuote(
                        defaultMarket, min, max, avg, null, "LAHORE_SABZI_MANDI", priceDate));
            } catch (NumberFormatException ignored) {
                // Skip non-numeric rate cards
            }
        }
        return result;
    }

    private String mapSabziTitleToCrop(String title) {
        return switch (title) {
            case "white potato", "potato" -> "Potato";
            case "red onion", "onion" -> "Onion";
            case "red tomato", "tomato" -> "Tomato";
            case "mango" -> "Mango";
            default -> null;
        };
    }

    private String fetchBody(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json,text/html,*/*")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + response.statusCode() + " from " + url);
        }
        return response.body();
    }
}
