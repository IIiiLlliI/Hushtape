package com.example.hushtape.offline

import com.example.hushtape.recording.storage.SavedRecording
import java.util.UUID

internal enum class TranscriptionStatus {
    Waiting, Running, Paused, Done, Failed, Cancelled;

    val pending get() = this == Waiting || this == Running || this == Paused
}

/** 单次提交的任务快照。录音标识关联原音，token 区分同一录音的不同执行批次。 */
internal data class TranscriptionJob(
    val recordingId: String,
    val token: String,
    val status: TranscriptionStatus = TranscriptionStatus.Waiting,
    val processedMillis: Long = 0,
    val failureReason: String? = null,
    val pausedByRecording: Boolean = false,
) {
    val pending get() = status.pending

    /**
     * 进度按已处理时长占录音总时长的比例计算。
     * 文字阶段即使到结尾也最多显示 99%，等完整结果提交才显示 100%。
     */
    fun percent(durationMillis: Long): Int = when {
        status == TranscriptionStatus.Done -> 100
        durationMillis <= 0 -> 0
        else -> (processedMillis.toDouble() / durationMillis * 100).toInt()
            .coerceIn(0, 99)
    }
}

/** 队列状态与排序规则。纯状态变换不直接启动服务或执行文件写入。 */
internal data class TranscriptionQueueState(
    val jobs: List<TranscriptionJob> = emptyList(),
    val automatic: Boolean = false,
    val askAboutAutomatic: Boolean = true,
    val waitingForMicrophone: Boolean = false,
    val storageFailed: Boolean = false,
    val serviceFailed: Boolean = false,
) {
    /** 录音只抢占正在执行的任务。原本就暂停的任务不标记为录音暂停，释放时不会被误恢复。 */
    fun holdForRecording() = copy(waitingForMicrophone = true, jobs = jobs.map {
        if (it.status == TranscriptionStatus.Running) it.copy(
            status = TranscriptionStatus.Paused,
            pausedByRecording = true
        ) else it
    })

    /** 解除录音占用，只恢复由录音抢占的任务，保留用户主动暂停状态。 */
    fun releaseRecordingHold() = copy(waitingForMicrophone = false, jobs = jobs.map {
        if (it.status == TranscriptionStatus.Paused && it.pausedByRecording)
            it.copy(status = TranscriptionStatus.Waiting, pausedByRecording = false)
        else it
    })

    // 运行项优先，否则取第一个等待项。手动暂停不会阻挡后面的任务。
    val running get() = jobs.firstOrNull { it.status == TranscriptionStatus.Running }
    val next get() = running ?: jobs.firstOrNull { it.status == TranscriptionStatus.Waiting }

    fun enqueue(recordingId: String, token: String = UUID.randomUUID().toString()): TranscriptionQueueState {
        if (jobs.any { it.recordingId == recordingId && it.pending }) return this
        return copy(jobs = jobs.filterNot { it.recordingId == recordingId } + TranscriptionJob(recordingId, token))
    }

    /** 候选按创建时间排列。重试的旧记录从历史移除，新批次一次追加在队尾。 */
    fun enqueueBatch(candidates: List<SavedRecording>): TranscriptionQueueState {
        val ids = candidates.mapTo(linkedSetOf()) { it.id }
        val retained = jobs.filterNot { it.recordingId in ids }
        return copy(jobs = retained + ids.map { TranscriptionJob(it, UUID.randomUUID().toString()) })
    }

    /** 使用执行 token 匹配状态更新，旧批次不得覆盖同一录音重新提交后的任务。 */
    fun update(
        token: String, status: TranscriptionStatus, processedMillis: Long? = null, failureReason: String? = null
    ) = copy(
        jobs = jobs.map {
            if (it.token == token) it.copy(
                status = status, processedMillis = processedMillis ?: it.processedMillis,
                pausedByRecording = false, failureReason = failureReason
            ) else it
        },
    )

    fun movableJobs(): List<TranscriptionJob> {
        val waiting = jobs.filter { it.status == TranscriptionStatus.Waiting }
        // 队首已经因录音暂停时，它不在 waiting 中，不能再锁住后面第一条。
        val reserveFirst = waitingForMicrophone && jobs.none { it.pausedByRecording || it.status == TranscriptionStatus.Running }
        return if (reserveFirst) waiting.drop(1) else waiting
    }

    /** 拖动途中任务可能开始或被取消，提交时只替换仍属于同一批的等待项。 */
    fun reorderWaiting(tokens: List<String>): TranscriptionQueueState? {
        val byToken = movableJobs().associateBy { it.token }
        if (tokens.size != byToken.size || tokens.toSet() != byToken.keys) return null
        val iterator = tokens.iterator()
        return copy(jobs = jobs.map { if (it.token in byToken) byToken.getValue(iterator.next()) else it })
    }

    /** 重启后执行器和麦克风预占均已失效，手动暂停仍保留。 */
    fun recoverInterrupted() = copy(waitingForMicrophone = false, jobs = jobs.map {
        if (it.status == TranscriptionStatus.Running || it.pausedByRecording)
            it.copy(status = TranscriptionStatus.Waiting, pausedByRecording = false)
        else it
    })
}

internal fun batchCandidates(
    recordings: List<SavedRecording>, queue: TranscriptionQueueState
): List<SavedRecording> {
    val excluded = queue.jobs.asSequence()
        .filter { it.pending || it.status == TranscriptionStatus.Done }
        .mapTo(hashSetOf()) { it.recordingId }
    return recordings.filterNot { it.hasTranscriptResult || it.id in excluded }
        .sortedWith(compareBy({ it.createdAt }, { it.id }))
}
