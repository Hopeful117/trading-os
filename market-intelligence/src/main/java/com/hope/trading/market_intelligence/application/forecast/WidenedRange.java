package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck.Category;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The wider values of {@code RANGE_4H_V2} when an announcement falls in the four hours (Story 0320). The method is under
 * check: its values are recorded and never shown (ADR-113). The table is frozen.
 */
final class WidenedRange {
    private static final String TABLE = "/forecast/range-4h-v2.csv";
    /** By category, the real range divided by the V1 median, at each of {@link RangeForecastCalculator#LEVELS}. */
    private static final Map<Category, double[]> QUANTILES = read();

    private WidenedRange() { }

    /** Never under V1, and the largest value of the categories at each level. */
    static double[] values(double[] v1, List<Category> categories) {
        double median = v1[RangeForecastCalculator.LEVELS.indexOf(50)];
        double[] values = v1.clone();
        for (Category category : categories) {
            double[] ratios = QUANTILES.get(category);
            for (int level = 0; level < values.length; level++) {
                values[level] = Math.max(values[level], median * ratios[level]);
            }
        }
        return values;
    }

    private static Map<Category, double[]> read() {
        Map<Category, double[]> table = new EnumMap<>(Category.class);
        try (InputStream input = Objects.requireNonNull(WidenedRange.class.getResourceAsStream(TABLE), TABLE);
             BufferedReader lines = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            lines.lines().filter(line -> !line.startsWith("#") && !line.startsWith("category,")).forEach(line -> {
                String[] cells = line.split(",");
                table.put(Category.valueOf(cells[0]), Arrays.stream(cells, 1, 1 + RangeForecastCalculator.LEVELS.size())
                        .mapToDouble(Double::parseDouble).toArray());
            });
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        if (table.size() != Category.values().length) throw new IllegalStateException("Incomplete table " + TABLE);
        return table;
    }
}
