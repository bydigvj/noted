package com.briefradar.app.worker

import androidx.work.multiprocess.RemoteWorkerService

/**
 * Bound in AndroidManifest.xml to android:process=":ai".
 * All heavy Tier A/B/C inference runs inside this isolated process so the main
 * NotificationListenerService stays under ~35 MB PSS and 100% of native AI RAM
 * is reclaimed by the OS when inference finishes.
 */
class AiRemoteWorkerService : RemoteWorkerService()
