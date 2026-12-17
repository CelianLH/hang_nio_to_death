package com.rainccup.unitykt.core.model

import java.io.Serializable

/** 单条失败记录。对象级失败不中断整包处理。 */
data class ExportFailure(
    val stage: String,
    val subject: String,
    val message: String,
) : Serializable

data class ExportReport(
    val bundlePath: String,
    val blockCount: Int,
    val nodeCount: Int,
    val objectCount: Int,
    val writtenFiles: List<String>,
    val failures: List<ExportFailure>,
) : Serializable {
    val success: Boolean get() = failures.isEmpty()
}
