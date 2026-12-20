package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * Separate storage for FSRS-6 parameter sets so review_history records only store
 * a lightweight parameterSetId reference rather than repeating all 21 weights per row.
 * Historical parameter sets are preserved and never overwritten.
 */
@Serializable
@Entity(
    tableName = "fsrs_parameter_sets",
    indices = [Index("isActive")]
)
data class FsrsParameterSetEntity(
    @PrimaryKey val parameterSetId: String,
    val schedulerVersion: String = DEFAULT_SCHEDULER_VERSION,
    val algorithmName: String = DEFAULT_ALGORITHM_NAME,
    val parameters: List<Double> = DEFAULT_PARAMETERS,
    val source: FsrsParameterSetSource = FsrsParameterSetSource.DEFAULT,
    val createdAt: Long = System.currentTimeMillis(),
    val activatedAt: Long? = null,
    val isActive: Boolean = false
) {
    companion object {
        const val DEFAULT_PARAMETER_SET_ID = "default_fsrs6_v1"
        const val DEFAULT_SCHEDULER_VERSION = "FSRS-6-v1"
        const val DEFAULT_ALGORITHM_NAME = "FSRS-6"

        /**
         * Exact official FSRS4Anki v6.1.3 (FSRS-6, 21-parameter) default weights
         * matching FsrsScheduler.W verbatim.
         */
        val DEFAULT_PARAMETERS: List<Double> = listOf(
            0.212, 1.2931, 2.3065, 8.2956,
            6.4133, 0.8334, 3.0194, 0.001,
            1.8722, 0.1666, 0.796,
            1.4835, 0.0614, 0.2629, 1.6483,
            0.6014, 1.8729,
            0.5425, 0.0912, 0.0658,
            0.1542
        )

        const val DEFAULT_PARAMETERS_JSON =
            "[0.212,1.2931,2.3065,8.2956,6.4133,0.8334,3.0194,0.001,1.8722,0.1666,0.796,1.4835,0.0614,0.2629,1.6483,0.6014,1.8729,0.5425,0.0912,0.0658,0.1542]"

        fun createDefault(timestamp: Long = System.currentTimeMillis()): FsrsParameterSetEntity =
            FsrsParameterSetEntity(
                parameterSetId = DEFAULT_PARAMETER_SET_ID,
                schedulerVersion = DEFAULT_SCHEDULER_VERSION,
                algorithmName = DEFAULT_ALGORITHM_NAME,
                parameters = DEFAULT_PARAMETERS,
                source = FsrsParameterSetSource.DEFAULT,
                createdAt = timestamp,
                activatedAt = timestamp,
                isActive = true
            )
    }
}
