package com.hope.trading.market_intelligence.application.forecast;

import com.hope.trading.market_intelligence.application.forecast.AnnouncementCheck.Category;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** The same rule as {@code plan_bench.widening} (Story 0320). */
class WidenedRangeTest {
    @Test
    void multipliesTheMedianByTheFrozenTable() {
        assertThat(WidenedRange.values(new double[]{0.5, 1, 1.5, 2}, List.of(Category.FED)))
                .containsExactly(new double[]{1.755973, 3.369172, 5.019202, 6.230978}, within(1e-12));
    }

    @Test
    void isNeverUnderV1AndTakesTheLargestCategoryAtEachLevel() {
        double[] v1 = {2, 1, 1.5, 9};
        // US_CPI and UK_CPI: 0.97 and 0.79 at 10, 1.66 and 1.37 at 50, 2.26 and 1.98 at 80, 2.81 and 2.32 at 90.
        assertThat(WidenedRange.values(v1, List.of(Category.UK_CPI, Category.US_CPI)))
                .containsExactly(new double[]{2, 1.661171, 2.262763, 9}, within(1e-12));
        assertThat(WidenedRange.values(v1, List.of())).containsExactly(v1);
        assertThat(v1).containsExactly(2, 1, 1.5, 9);
    }
}
