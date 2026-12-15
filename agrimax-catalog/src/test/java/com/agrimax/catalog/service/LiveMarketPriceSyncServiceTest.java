package com.agrimax.catalog.service;

import com.agrimax.catalog.dto.LivePriceQuote;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.BufferedReader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(MockitoExtension.class)
class LiveMarketPriceSyncServiceTest {

    @Mock
    private CropService cropService;

    private LiveMarketPriceSyncService service;

    @BeforeEach
    void setUp() {
        service = new LiveMarketPriceSyncService(cropService, new ObjectMapper());
    }

    @Test
    void parsesYahooFuturesAndLiveUsdPkrIntoPerKgAndPercentChange() throws Exception {
        String fxJson = """
                {"result":"success","rates":{"PKR":276.80}}
                """;
        BigDecimal usdToPkr = service.parseUsdToPkr(fxJson);
        assertEquals(0, new BigDecimal("276.80").compareTo(usdToPkr));

        String cornJson = """
                {"chart":{"result":[{"meta":{
                  "symbol":"ZC=F","currency":"USX",
                  "regularMarketPrice":444.75,
                  "regularMarketDayLow":443.50,
                  "regularMarketDayHigh":446.75,
                  "chartPreviousClose":431.75,
                  "regularMarketTime":1797330620
                }}]}}
                """;
        // (444.75 / 100) / 25.4012 * 276.80 = 48.4648... -> 48.46 PKR/kg
        LivePriceQuote corn = service.parseYahooQuote(
                cornJson,
                usdToPkr,
                new BigDecimal("1").divide(new BigDecimal("25.4012"), 8, java.math.RoundingMode.HALF_UP),
                new BigDecimal("100"),
                "CBOT Global · Live FX",
                "CBOT_LIVE_FX"
        );

        assertEquals(new BigDecimal("48.46"), corn.avgPrice());
        assertEquals(new BigDecimal("48.33"), corn.minPrice());
        assertEquals(new BigDecimal("48.68"), corn.maxPrice());
        // (444.75 - 431.75) / 431.75 * 100 = +3.01%
        assertEquals(new BigDecimal("3.01"), corn.changePercent());
        assertEquals("CBOT_LIVE_FX", corn.source());
    }

    @Test
    void parsesWfpPakistanCsvAcrossMarketsAndComputesMomChangePercent() throws Exception {
        String csv = """
                date,admin1,admin2,market,market_id,latitude,longitude,category,commodity,commodity_id,unit,priceflag,pricetype,currency,price,usdprice
                2026-09-15,PUNJAB,Lahore,Lahore,294,31.5,74.3,cereals and tubers,Wheat,84,KG,actual,Retail,PKR,120,0.43
                2026-09-15,SINDH,Karachi,Karachi,293,24.9,67.0,cereals and tubers,Wheat,84,KG,actual,Retail,PKR,130,0.47
                2026-10-15,PUNJAB,Lahore,Lahore,294,31.5,74.3,cereals and tubers,Wheat,84,KG,actual,Retail,PKR,127,0.46
                2026-10-15,SINDH,Karachi,Karachi,293,24.9,67.0,cereals and tubers,Wheat,84,KG,actual,Retail,PKR,136,0.49
                2026-10-15,PUNJAB,Multan,Multan,296,30.2,71.4,cereals and tubers,"Rice (basmati, broken)",122,KG,actual,Retail,PKR,240,0.87
                2026-10-15,PUNJAB,Lahore,Lahore,294,31.5,74.3,pulses and nuts,Lentils (gram),1378,KG,actual,Retail,PKR,300,1.08
                2026-10-15,SINDH,Karachi,Karachi,293,24.9,67.0,pulses and nuts,Lentils (masur),61,KG,actual,Retail,PKR,275,0.99
                """;

        Map<String, LivePriceQuote> quotes = service.parseWfpCsv(new BufferedReader(new StringReader(csv)));

        assertEquals(4, quotes.size());
        LivePriceQuote wheat = quotes.get("Wheat");
        assertNotNull(wheat);
        assertEquals(LocalDate.of(2026, 10, 15), wheat.priceDate());
        assertEquals(new BigDecimal("127.00"), wheat.minPrice());
        assertEquals(new BigDecimal("136.00"), wheat.maxPrice());
        assertEquals(new BigDecimal("131.50"), wheat.avgPrice());
        // Prev avg = 125.00 -> (131.50 - 125.00) / 125.00 * 100 = +5.20%
        assertEquals(new BigDecimal("5.20"), wheat.changePercent());
        assertTrue(wheat.marketName().contains("Lahore"));
        assertTrue(wheat.marketName().contains("Karachi"));

        assertEquals(new BigDecimal("240.00"), quotes.get("Rice").avgPrice());
        assertEquals(new BigDecimal("300.00"), quotes.get("Chickpea").avgPrice());
        assertEquals(new BigDecimal("275.00"), quotes.get("Lentil").avgPrice());
    }

    @Test
    void parsesSabziMandiHtmlRateCardsForProduceAndMango() {
        String html = """
                <div class="rate-card">
                  <div class="rate-card-header"><h3 class="rate-card-title">White Potato</h3></div>
                  <div class="rate-card-price"><span class="price-label">Price Range / kg</span><div class="price-value"><small>Rs.</small> 80 - 95</div></div>
                </div>
                <div class="rate-card">
                  <div class="rate-card-header"><h3 class="rate-card-title">Red Onion</h3></div>
                  <div class="rate-card-price"><span class="price-label">Price Range / kg</span><div class="price-value"><small>Rs.</small> 120 - 140</div></div>
                </div>
                <div class="rate-card">
                  <div class="rate-card-header"><h3 class="rate-card-title">Red Tomato</h3></div>
                  <div class="rate-card-price"><span class="price-label">Price Range / kg</span><div class="price-value"><small>Rs.</small> 150 - 180</div></div>
                </div>
                <div class="rate-card">
                  <div class="rate-card-header"><h3 class="rate-card-title">Mango</h3></div>
                  <div class="rate-card-price"><span class="price-label">Price Range / kg</span><div class="price-value"><small>Rs.</small> 300 - 400</div></div>
                </div>
                """;

        LocalDate today = LocalDate.of(2026, 12, 15);
        Map<String, LivePriceQuote> quotes = service.parseSabziMandiHtml(html, "Lahore Sabzi Mandi", today);

        assertEquals(4, quotes.size());
        assertEquals(new BigDecimal("87.50"), quotes.get("Potato").avgPrice());
        assertEquals(new BigDecimal("130.00"), quotes.get("Onion").avgPrice());
        assertEquals(new BigDecimal("165.00"), quotes.get("Tomato").avgPrice());
        assertEquals(new BigDecimal("350.00"), quotes.get("Mango").avgPrice());
        assertEquals("LAHORE_SABZI_MANDI", quotes.get("Potato").source());
    }
}
