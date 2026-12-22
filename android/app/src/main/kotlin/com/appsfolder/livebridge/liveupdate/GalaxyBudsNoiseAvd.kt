package com.kakao.taxi.liveupdate

import com.kakao.taxi.R

/**
 * Round 414: host-AVD overlay slots for 3/4-mode noise
 * sliders, one ProgressBar per ordered pair and phase
 * (travel + arrival variants a0/a55/a75/a87;
 * a75 exists only for four-mode two-step pairs), exactly like
 * the golden two-mode train/liquid overlays: SystemUI
 * starts the AnimatedVectorDrawable itself, so the
 * train and liquid levels interpolate at display vsync
 * with only travel + arrival notifies per switch.
 * Generated pair geometry lives in res/drawable
 * buds_m{3,4}_*_vector.xml and res/animator.
 */
internal object GalaxyBudsNoiseAvd {

    fun slotIds(modeCount: Int): List<Int> = when (modeCount) {
        3 -> listOf(
            R.id.buds_m3_0_1_travel, R.id.buds_m3_0_1_a0, R.id.buds_m3_0_1_a55,
            R.id.buds_m3_0_1_a87, R.id.buds_m3_0_2_travel, R.id.buds_m3_0_2_a0,
            R.id.buds_m3_0_2_a55, R.id.buds_m3_0_2_a87, R.id.buds_m3_1_0_travel,
            R.id.buds_m3_1_0_a0, R.id.buds_m3_1_0_a55, R.id.buds_m3_1_0_a87,
            R.id.buds_m3_1_2_travel, R.id.buds_m3_1_2_a0, R.id.buds_m3_1_2_a55,
            R.id.buds_m3_1_2_a87, R.id.buds_m3_2_0_travel, R.id.buds_m3_2_0_a0,
            R.id.buds_m3_2_0_a55, R.id.buds_m3_2_0_a87, R.id.buds_m3_2_1_travel,
            R.id.buds_m3_2_1_a0, R.id.buds_m3_2_1_a55, R.id.buds_m3_2_1_a87,
        )
        4 -> listOf(
            R.id.buds_m4_0_1_travel, R.id.buds_m4_0_1_a0, R.id.buds_m4_0_1_a55,
            R.id.buds_m4_0_1_a87, R.id.buds_m4_0_2_travel, R.id.buds_m4_0_2_a0,
            R.id.buds_m4_0_2_a55, R.id.buds_m4_0_2_a75,
            R.id.buds_m4_0_2_a87, R.id.buds_m4_0_3_travel,
            R.id.buds_m4_0_3_a0, R.id.buds_m4_0_3_a55, R.id.buds_m4_0_3_a87,
            R.id.buds_m4_1_0_travel, R.id.buds_m4_1_0_a0, R.id.buds_m4_1_0_a55,
            R.id.buds_m4_1_0_a87, R.id.buds_m4_1_2_travel, R.id.buds_m4_1_2_a0,
            R.id.buds_m4_1_2_a55, R.id.buds_m4_1_2_a87, R.id.buds_m4_1_3_travel,
            R.id.buds_m4_1_3_a0, R.id.buds_m4_1_3_a55, R.id.buds_m4_1_3_a75,
            R.id.buds_m4_1_3_a87,
            R.id.buds_m4_2_0_travel, R.id.buds_m4_2_0_a0, R.id.buds_m4_2_0_a55,
            R.id.buds_m4_2_0_a87, R.id.buds_m4_2_1_travel, R.id.buds_m4_2_1_a0,
            R.id.buds_m4_2_1_a55, R.id.buds_m4_2_1_a87, R.id.buds_m4_2_3_travel,
            R.id.buds_m4_2_3_a0, R.id.buds_m4_2_3_a55, R.id.buds_m4_2_3_a87,
            R.id.buds_m4_3_0_travel, R.id.buds_m4_3_0_a0, R.id.buds_m4_3_0_a55,
            R.id.buds_m4_3_0_a87, R.id.buds_m4_3_1_travel, R.id.buds_m4_3_1_a0,
            R.id.buds_m4_3_1_a55, R.id.buds_m4_3_1_a75,
            R.id.buds_m4_3_1_a87, R.id.buds_m4_3_2_travel,
            R.id.buds_m4_3_2_a0, R.id.buds_m4_3_2_a55, R.id.buds_m4_3_2_a87,
        )
        else -> emptyList()
    }

    /**
     * Round 429: settled-layer slots, one plain-vector
     * ProgressBar per mode count and selected index, in
     * the same slot form as the sliding AVD overlays so
     * SystemUI rasterizes the circles at the same bounds
     * and scale at rest as while sliding. The bitmap
     * never draws circles any more; exactly one settled
     * slot is visible at rest and none while sliding.
     */
    fun settledSlotIds(modeCount: Int): List<Int> = when (modeCount) {
        2 -> listOf(
            R.id.buds_settled_m2_0, R.id.buds_settled_m2_1
        )
        3 -> listOf(
            R.id.buds_settled_m3_0, R.id.buds_settled_m3_1,
            R.id.buds_settled_m3_2
        )
        4 -> listOf(
            R.id.buds_settled_m4_0, R.id.buds_settled_m4_1,
            R.id.buds_settled_m4_2, R.id.buds_settled_m4_3
        )
        else -> emptyList()
    }

    /** Settled slot for [selectedIndex], or null outside 2-4 modes. */
    fun settledSlotId(modeCount: Int, selectedIndex: Int): Int? =
        settledSlotIds(modeCount).getOrNull(selectedIndex)

    /** Active slot for a switch, or null outside 3/4 modes. */
    fun slotId(
        modeCount: Int,
        fromIndex: Int,
        targetIndex: Int,
        arriving: Boolean,
        arrivalVariantProgress: Float
    ): Int? {
        val phase = if (!arriving) {
            "travel"
        } else when (arrivalVariantProgress) {
            0f -> "a0"
            0.55f -> "a55"
            0.75f -> "a75"
            else -> "a87"
        }
        return slots["$modeCount:$fromIndex>$targetIndex:$phase"]
    }

    private val slots: Map<String, Int> = mapOf(
        "3:0>1:travel" to R.id.buds_m3_0_1_travel,
        "3:0>1:a0" to R.id.buds_m3_0_1_a0,
        "3:0>1:a55" to R.id.buds_m3_0_1_a55,
        "3:0>1:a87" to R.id.buds_m3_0_1_a87,
        "3:0>2:travel" to R.id.buds_m3_0_2_travel,
        "3:0>2:a0" to R.id.buds_m3_0_2_a0,
        "3:0>2:a55" to R.id.buds_m3_0_2_a55,
        "3:0>2:a87" to R.id.buds_m3_0_2_a87,
        "3:1>0:travel" to R.id.buds_m3_1_0_travel,
        "3:1>0:a0" to R.id.buds_m3_1_0_a0,
        "3:1>0:a55" to R.id.buds_m3_1_0_a55,
        "3:1>0:a87" to R.id.buds_m3_1_0_a87,
        "3:1>2:travel" to R.id.buds_m3_1_2_travel,
        "3:1>2:a0" to R.id.buds_m3_1_2_a0,
        "3:1>2:a55" to R.id.buds_m3_1_2_a55,
        "3:1>2:a87" to R.id.buds_m3_1_2_a87,
        "3:2>0:travel" to R.id.buds_m3_2_0_travel,
        "3:2>0:a0" to R.id.buds_m3_2_0_a0,
        "3:2>0:a55" to R.id.buds_m3_2_0_a55,
        "3:2>0:a87" to R.id.buds_m3_2_0_a87,
        "3:2>1:travel" to R.id.buds_m3_2_1_travel,
        "3:2>1:a0" to R.id.buds_m3_2_1_a0,
        "3:2>1:a55" to R.id.buds_m3_2_1_a55,
        "3:2>1:a87" to R.id.buds_m3_2_1_a87,
        "4:0>1:travel" to R.id.buds_m4_0_1_travel,
        "4:0>1:a0" to R.id.buds_m4_0_1_a0,
        "4:0>1:a55" to R.id.buds_m4_0_1_a55,
        "4:0>1:a87" to R.id.buds_m4_0_1_a87,
        "4:0>2:travel" to R.id.buds_m4_0_2_travel,
        "4:0>2:a0" to R.id.buds_m4_0_2_a0,
        "4:0>2:a55" to R.id.buds_m4_0_2_a55,
        "4:0>2:a75" to R.id.buds_m4_0_2_a75,
        "4:0>2:a87" to R.id.buds_m4_0_2_a87,
        "4:0>3:travel" to R.id.buds_m4_0_3_travel,
        "4:0>3:a0" to R.id.buds_m4_0_3_a0,
        "4:0>3:a55" to R.id.buds_m4_0_3_a55,
        "4:0>3:a87" to R.id.buds_m4_0_3_a87,
        "4:1>0:travel" to R.id.buds_m4_1_0_travel,
        "4:1>0:a0" to R.id.buds_m4_1_0_a0,
        "4:1>0:a55" to R.id.buds_m4_1_0_a55,
        "4:1>0:a87" to R.id.buds_m4_1_0_a87,
        "4:1>2:travel" to R.id.buds_m4_1_2_travel,
        "4:1>2:a0" to R.id.buds_m4_1_2_a0,
        "4:1>2:a55" to R.id.buds_m4_1_2_a55,
        "4:1>2:a87" to R.id.buds_m4_1_2_a87,
        "4:1>3:travel" to R.id.buds_m4_1_3_travel,
        "4:1>3:a0" to R.id.buds_m4_1_3_a0,
        "4:1>3:a55" to R.id.buds_m4_1_3_a55,
        "4:1>3:a75" to R.id.buds_m4_1_3_a75,
        "4:1>3:a87" to R.id.buds_m4_1_3_a87,
        "4:2>0:travel" to R.id.buds_m4_2_0_travel,
        "4:2>0:a0" to R.id.buds_m4_2_0_a0,
        "4:2>0:a55" to R.id.buds_m4_2_0_a55,
        "4:2>0:a75" to R.id.buds_m4_2_0_a75,
        "4:2>0:a87" to R.id.buds_m4_2_0_a87,
        "4:2>1:travel" to R.id.buds_m4_2_1_travel,
        "4:2>1:a0" to R.id.buds_m4_2_1_a0,
        "4:2>1:a55" to R.id.buds_m4_2_1_a55,
        "4:2>1:a87" to R.id.buds_m4_2_1_a87,
        "4:2>3:travel" to R.id.buds_m4_2_3_travel,
        "4:2>3:a0" to R.id.buds_m4_2_3_a0,
        "4:2>3:a55" to R.id.buds_m4_2_3_a55,
        "4:2>3:a87" to R.id.buds_m4_2_3_a87,
        "4:3>0:travel" to R.id.buds_m4_3_0_travel,
        "4:3>0:a0" to R.id.buds_m4_3_0_a0,
        "4:3>0:a55" to R.id.buds_m4_3_0_a55,
        "4:3>0:a87" to R.id.buds_m4_3_0_a87,
        "4:3>1:travel" to R.id.buds_m4_3_1_travel,
        "4:3>1:a0" to R.id.buds_m4_3_1_a0,
        "4:3>1:a55" to R.id.buds_m4_3_1_a55,
        "4:3>1:a75" to R.id.buds_m4_3_1_a75,
        "4:3>1:a87" to R.id.buds_m4_3_1_a87,
        "4:3>2:travel" to R.id.buds_m4_3_2_travel,
        "4:3>2:a0" to R.id.buds_m4_3_2_a0,
        "4:3>2:a55" to R.id.buds_m4_3_2_a55,
        "4:3>2:a87" to R.id.buds_m4_3_2_a87,
    )
}
