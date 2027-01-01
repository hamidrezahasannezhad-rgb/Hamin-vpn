package com.v2ray.ang.dto

import com.v2ray.ang.hamin.v3.select.TestSample
import java.io.Serializable

/** One persisted delay-test result delivered from the task process to the UI. */
data class RealPingResult(
    val guid: String,
    val sample: TestSample,
) : Serializable {
    val delayMillis: Long get() = sample.delayMillis
}
