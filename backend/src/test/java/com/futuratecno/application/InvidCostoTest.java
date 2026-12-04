package com.futuratecno.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class InvidCostoTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void leSacaElIvaAlPrecioFinal() throws Exception {
        // FINAL_PRICE $ 1.105.000 con dólar a 1.000 → US$ 1.000 sin IVA (no 1.105).
        assertThat(InvidImportService.costoUsdInvid(json.readTree("{\"CURRENCY\":\"ARS\"}"),
                new BigDecimal("1105000"), new BigDecimal("1000"))).isEqualByComparingTo("1000.00");
        assertThat(InvidImportService.costoUsdInvid(json.readTree("{\"CURRENCY\":\"USD\"}"),
                new BigDecimal("221"), new BigDecimal("1000"))).isEqualByComparingTo("200.00");
    }
}
