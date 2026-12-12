package nl.roeicoach.live

import kotlinx.coroutines.delay
import nl.roeicoach.sessions.SessionsViewModel
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.fmt
import platform.Foundation.NSBundle
import platform.Foundation.NSUserDefaults

/**
 * CI only (`-screen live -livecamera debug`): the whole live flow on a test video from the bundle (there is no camera in the simulator), with messages in the console that the workflow waits for
 * to take its screenshots: `LIVE_TRACKING` (rower found, tempo running), `LIVE_RECORDING` (recording), `LIVE_SAVED` (sidecar and session saved; the "Opname bewaard" dialog),
 * `LIVE_SESSIONS` (the session in the overview, "not yet analysed") and `LIVE_ANALYSED` (the heavy analysis on the recorded video, the session opened).
 * The video is a public-domain photo on a grey canvas (see `iosApp/scripts/fetch-test-assets.sh`), not a real rower.
 */
suspend fun runLiveDemo(vm: LiveViewModel, sessions: SessionsViewModel, source: DebugVideoCameraSource, defaults: NSUserDefaults, hold: suspend () -> Unit) {
    val videoName = defaults.stringForKey("livevideo") ?: "analyse-live"
    val path = NSBundle.mainBundle.pathForResource(videoName, "mp4") ?: error("$videoName.mp4 is missing from the bundle")
    val recordSec = defaults.stringForKey("liverecordsec")?.toDoubleOrNull() ?: 4.0
    vm.replay = true
    vm.liveOpen = true
    vm.enter()
    // `-livegps debug`: the simulated boat (the replay screen has no GPS lifecycle of its own)
    if (defaults.stringForKey("livegps") == "debug") vm.startGps(true)
    source.start(path)
    delay(1500)
    // tap on the middle of the picture, where the person of the test video stands
    vm.onTapRower(0.5, 0.5)
    var waited = 0
    while ((vm.view?.hasPerson != true || vm.engine.stats.framesDone < 30) && waited < 900) {
        // the slow simulator can lose the small person: tap again, as the coach would
        if (vm.lostNotice) vm.onTapRower(0.5, 0.5)
        delay(100); waited++
    }
    val v = vm.view
    val st = vm.engine.stats
    logInfo("RoeiCoach", "LIVE_TRACKING hasPerson=${v?.hasPerson} roi=${v?.roi?.let { "${fmt(it.x, 3)},${fmt(it.y, 3)},${fmt(it.w, 3)},${fmt(it.h, 3)}" }} framesIn=${st.framesIn} framesDone=${st.framesDone} dropped=${st.framesDropped} " +
        "fps=${fmt(vm.engine.governor.fps, 0)} avgMs=${fmt(vm.engine.governor.avgMs, 1)} poseMs=${fmt(st.poseMs, 1)} spm=${v?.spm?.let { fmt(it, 1) }} strokes=${v?.strokeCount} delegate=${vm.engine.delegateUsed} model=${nl.roeicoach.analysis.PoseModel.forUse(nl.roeicoach.analysis.PoseUse.Live).modelName}")
    logInfo("RoeiCoach", "LIVE_GPS hasFix=${vm.gps.hasFix} speedMps=${vm.gps.speedMps?.let { fmt(it, 2) }} split=${vm.gps.splitSec?.let { GpsMath.formatSplit(it) }} denied=${vm.gpsDenied}")
    hold()
    // recording of a few seconds: the writer gets the same samples as the engine
    vm.startRecording(source.core)
    waited = 0
    while (vm.rec !is RecState.Recording && waited < 100) { delay(100); waited++ }
    logInfo("RoeiCoach", "LIVE_RECORDING state=${vm.rec::class.simpleName}")
    hold()
    // the length of the recording is video time, not wall time: the simulator plays slower than real time
    val from = source.core.lastFrameSec
    waited = 0
    while (source.core.lastFrameSec - from < recordSec && !source.ended && waited < 3000) { if (vm.lostNotice) vm.onTapRower(0.5, 0.5); delay(100); waited++ }
    vm.stopRecording(source.core)
    waited = 0
    while (vm.rec !is RecState.Saved && vm.rec !is RecState.Failed && waited < 1200) { delay(100); waited++ }
    when (val r = vm.rec) {
        is RecState.Saved -> logInfo("RoeiCoach", "LIVE_SAVED name=${r.name} frames=${r.frames} durationSec=${fmt(r.durationSec, 2)} sessionId=${r.sessionId}")
        is RecState.Failed -> { logInfo("RoeiCoach", "LIVE_FAILED reason=${r.reason}"); return }
        else -> { logInfo("RoeiCoach", "LIVE_FAILED timeout state=${r::class.simpleName}"); return }
    }
    hold()
    // as the coach would: "later", back to the home screen, then the session in the overview
    val id = (vm.rec as RecState.Saved).sessionId
    source.stopPlaying()
    vm.dismissRec()
    vm.exit()
    vm.liveOpen = false
    vm.replay = false
    sessions.open = true
    delay(1500)
    logInfo("RoeiCoach", "LIVE_SESSIONS count=${sessions.store.list().size} pending=${sessions.store.list().count { it.needsAnalysis }}")
    hold()
    if (id != null && defaults.boolForKey("liveanalyse")) {
        // "Analyseer nu": the heavy model on the recorded video, then the overview of the session
        sessions.analyse(id)
        waited = 0
        while (sessions.current == null && sessions.analyseMessage == null && waited < 3000) { delay(100); waited++ }
        logInfo("RoeiCoach", "LIVE_ANALYSED ok=${sessions.current != null} message=${sessions.analyseMessage != null} strokes=${sessions.current?.result?.strokeList?.size}")
        hold()
    }
}
