package app.spectra

import app.spectra.data.Json
import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ColorPipelineTest {
    private val base = DisplayBase(120,.8680144f)
    private val red = Tuning(listOf(100,60,100,100))
    private class Journal : ColorStore, AdjustmentStore {
        override var last: Adjustment? = null
        override var pause: Pause? = null
        override var pendingChange: DisplayChange? = null
        override var pendingNative: NativeTrial? = null
        override var owned: Composition? = null
        override var trialBase: Tuning? = null
        val confirmed = mutableSetOf<Tuning>()
        override fun approved(tuning: Tuning) = tuning.neutral || tuning in confirmed
        override fun approve(tuning: Tuning) { confirmed += tuning }
    }
    @Test fun historySkipsTransitionFramesAndExternalChangesReleaseThePin() = runTest {
        val port = Port()
        val ctrl = DisplayController(backgroundScope,{},{},Journal()){port}
        ctrl.connect(Access.SYSTEM)
        val start = Adjustment.from(ctrl.state.value.connection)!!
        val fade = AppFade(AppColors(120,Tuning()),AppColors(60,Tuning()),3)
        assertTrue(ctrl.applyStep(fade,1,fade.start){true})
        assertTrue(ctrl.finishRule(fade.end,null,fade.frame(1),start){true})
        assertEquals(listOf(120,60),ctrl.timeline.value.points.map { it.adjustment.value })
        assertEquals(ColorSource.APP,ctrl.source.value)
        assertTrue(ctrl.recall(0,ctrl.timeline.value))
        assertEquals(120,port.config.factor)
        assertTrue(ctrl.pinProfile(defaults()[5]))
        port.config = Composition(base)
        ctrl.inspect()
        assertNull(ctrl.pinned.value)
        assertEquals(ColorSource.OBSERVED,ctrl.source.value)
    }

    @Test fun normalConnectionsNeverOpenTheCompanion() = runTest {
        var attempts = 0
        val port = Port()
        val ctl = DisplayController(backgroundScope,{},{},Journal(),auxiliary={ _,_ ->
            attempts++
            ShellColors { port.query(it) }
        }) { port }
        ctl.connect(Access.SYSTEM)
        assertTrue(ctl.state.value.colors.matrix)
        assertNull(ctl.state.value.colors.native)
        assertTrue(ctl.apply(160))
        assertTrue(ctl.inspect())
        assertFalse(ctl.previewNative(NativeColors(1,16,1)))
        val shell = Port(2000)
        val pipeline = ColorPipeline(shell,shell,Journal(),0) { _,_ -> attempts++; null }
        assertEquals(shell.native,pipeline.probe().colors.native)
        pipeline.previewNative(shell.native.copy(level=16))
        pipeline.endNative(false)
        assertEquals(9,shell.native.level)
        assertEquals(0,attempts)
    }

    @Test fun oldTrialUsesTheOriginalRouteOnlyDuringRecovery() = runTest {
        val port = Port()
        val journal = Journal()
        val original = port.native
        journal.pendingNative = NativeTrial(original,original.copy(level=16),port.config,
            RecoveryAccess(Access.SYSTEM,1000),hybrid=true)
        port.query(ColorRequest.Setting(0,DisplaySetting.LEVEL,true,16))
        var opens = 0
        val writes = mutableListOf<DisplaySetting>()
        val main = ColorPipeline(port,port,journal,0) { _,_ ->
            opens++
            ShellColors { if (it.write) writes += it.key; port.query(it) }
        }
        assertTrue(main.probe(readOnly=true).recoveryPending)
        assertEquals(0,opens)
        assertTrue(ColorPipeline(port,port,journal,0).probe().recoveryPending)
        assertNotNull(journal.pendingNative)
        assertEquals(16,port.native.level)
        assertFalse(main.probe().recoveryPending)
        assertNull(journal.pendingNative)
        assertEquals(original,port.native)
        assertEquals(listOf(DisplaySetting.LEVEL),writes)
        assertNull(main.status.native)
        main.inspect()
        main.probe()
        assertEquals(1,opens)
    }
    @Test fun pinStopsAutomationUntilManualRelease()=runTest {
        val port=Port()
        val ctl=DisplayController(backgroundScope,{},{},Journal()){port}
        ctl.connect(Access.SYSTEM)
        assertTrue(ctl.pinProfile(defaults()[5]))
        assertEquals("preset5",ctl.pinned.value)
        assertFalse(ctl.apply(133,automatic=true))
        assertEquals(0,port.config.factor)
        ctl.releasePin()
        assertTrue(ctl.apply(130,automatic=true))
        assertTrue(ctl.pinProfile(defaults()[2]))
        assertTrue(ctl.apply(127))
        assertNull(ctl.pinned.value)
    }
    @Test fun verifiedHistorySupportsUndoAndRedoAndRejectsExternalChanges()=runTest {
        val port=Port()
        val ctl=DisplayController(backgroundScope,{},{},Journal()){port}
        ctl.connect(Access.SYSTEM)
        assertTrue(ctl.apply(145))
        val snapshot=ctl.timeline.value
        assertTrue(ctl.recall(0,snapshot))
        assertEquals(120,port.config.factor)
        assertFalse(ctl.recall(1,snapshot))
        assertTrue(ctl.recall(1,ctl.timeline.value))
        assertEquals(145,port.config.factor)
        port.config=Composition(base.copy(saturation=118))
        assertFalse(ctl.recall(0,ctl.timeline.value))
        assertEquals(118,port.config.factor)
    }
    @Test fun interruptedFadeCanResume() = runTest {
        val port = Port()
        val journal = Journal().apply { approve(red) }
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        val start = AppColors(120,Tuning())
        val fade=AppFade(start,AppColors(0,red),3)
        assertTrue(ctrl.applyStep(fade,1,start){true})
        assertFalse(journal.approved(fade.frame(1).tuning))
        assertEquals(PauseResult.RESTORED,ctrl.togglePause(120))
        assertEquals(Composition(base),port.config)
        val result=ctrl.togglePause(120)
        assertEquals("held="+ctrl.paused.value+" issue="+ctrl.state.value.issue,PauseResult.RESUMED,result)
        assertFalse(ctrl.paused.value)
        assertFalse(journal.approved(fade.frame(1).tuning))
        assertEquals(Composition(base),port.config)
    }
    @Test fun fullFadeCanResumeControl() = runTest {
        val port = Port()
        val journal = Journal().apply { approve(red) }
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.apply(0,tuning=red,automatic=true))
        assertEquals(PauseResult.RESTORED,ctrl.togglePause(120))
        assertEquals(PauseResult.RESUMED,ctrl.togglePause(120))
    }
    @Test fun zeroFilterCanBeReviewedOrSkipped() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        val zero=Tuning(edits=ColorEdits(effect=Effect.SEPIA,amount=0))
        assertEquals(Tuning().affine(base.dim),zero.affine(base.dim))
        val ok = ctrl.preview(zero)
        assertTrue("issue="+ctrl.state.value.issue+" pending="+journal.hasPending,ok || journal.approved(zero.effective()))
        if (ok) assertTrue(ctrl.endTrial(false))
        assertEquals(Composition(base),port.config)
    }
    @Test fun catalogFailureIsNotPermissionDenial() = runTest {
        val port = Port()
        var failures = 0
        val ctrl = DisplayController(backgroundScope,{}, {throw java.io.IOException("catalog write")},
            Journal(),onHistoryFailure={failures++}){port}
        ctrl.connect(Access.SYSTEM)
        val ok=ctrl.apply(0,"preset5")
        assertTrue(ok)
        assertEquals(1,failures)
        assertEquals(1,port.direct)
        val d=ctrl.state.value
        assertEquals(0,port.config.factor)
        assertTrue("display="+port.config.factor+" ok="+ok+" online="+d.connection.online+" issue="+d.issue+" current="+d.current,
            d.issue!=Problem.DENIED && d.connection.online && d.identified==0)
    }
    @Test fun reconnectCanRecoverFromASingleUnconfirmedWrite() = runTest {
        val port=Port()
        val ctrl=DisplayController(backgroundScope,{},{},Journal()){port}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.apply(130))
        val before=port.config
        port.onSend={port.config=before}
        assertFalse(ctrl.apply(135))
        assertEquals(Write.REFUSED,ctrl.state.value.connection.write)
        port.onSend=null
        ctrl.connect(Access.SYSTEM)
        val c=ctrl.state.value.connection
        val resumed=ctrl.apply(135)
        assertTrue("read="+c.read.value+" usable="+c.usable+" write="+c.write+" next manual change works="+resumed,
            resumed && c.usable && c.write!=Write.REFUSED)
    }
    @Test fun shortcutCycleSkipsAnUnavailableFavorite() = runTest {
        val port=Port(2000)
        val ctrl=DisplayController(backgroundScope,{},{},Journal()){port}
        ctrl.connect(Access.SHIZUKU)
        val pool=listOf(Profile("p","A",135,favorite=true),Profile("q","B",30,favorite=true))
        check(ctrl.state.value.colors.shellMax==120)
        val p = nextEligible(pool,ctrl.state.value) { it.neutral }!!
        assertTrue(ctrl.apply(p.value,p.id))
        assertNull(nextEligible(pool.take(1),ctrl.state.value) { it.neutral })
        assertEquals("issue="+ctrl.state.value.issue+" applied="+ctrl.state.value.active,"q",ctrl.state.value.active)
    }
    @Test fun lastProfileBootPolicyIncludesAutomaticAssignments() = runTest {
        val port = Port()
        var book=Catalog(last="preset1",standard="preset0",manual="preset1")
        val ctrl = DisplayController(backgroundScope,{},{id->book=book.copy(last=id)},Journal()){port}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.apply(0,"preset5",expected=120,automatic=true))
        assertTrue(ctrl.apply(120,expected=0,automatic=true))
        val r=app.spectra.data.Records(prefs=Preferences(boot=true,startup=true),catalog=book,ready=true)
        assertEquals(120,port.config.factor)
        assertEquals("preset5",r.bootProfile()?.id)
        assertEquals("preset5",r.startupProfile(ctrl.state.value)?.id)
        for ((choice,id) in mapOf(StartupChoice.STANDARD to "preset0",StartupChoice.MANUAL to "preset1")) {
            val data = r.copy(prefs=Json.preferences(Json.encode(r.prefs.copy(startupChoice=choice))),
                catalog=Json.catalog(Json.encode(book)))
            assertEquals(id,data.bootProfile()?.id)
            assertEquals(id,data.startupProfile(ctrl.state.value)?.id)
        }
    }

    @Test fun appReviewConfirmsButRestoresBeforeSavingTheLink() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        val start = Adjustment.from(ctrl.state.value.connection)!!
        assertTrue(ctrl.preview(red,135,start))
        assertTrue(ctrl.endTrial(true,restoreAfterApproval=true))
        assertEquals(Composition(base),port.config)
        assertTrue(journal.approved(red))
        assertFalse(journal.hasPending)
        val other = red.withContrast(110)
        assertTrue(ctrl.preview(other,0,start))
        advanceTimeBy(13000)
        assertEquals(Composition(base),port.config)
        assertFalse(journal.approved(other))
    }

    @Test fun supersededFramesAndGlobalPauseCannotWrite() = runTest {
        val port = Port()
        val journal = Journal().apply { approve(red) }
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        val start = AppColors(120,Tuning())
        val fade = AppFade(start,AppColors(0,red),3)
        assertFalse(ctrl.applyStep(fade,1,start){false})
        assertEquals(0,port.direct+port.matrices)
        assertTrue(ctrl.applyStep(fade,1,start){true})
        val mid = fade.frame(1)
        assertEquals(mid.value,port.config.factor)
        assertEquals(mid.tuning,port.config.tuning)
        assertFalse(journal.approved(mid.tuning))
        assertTrue(ctrl.apply(120,expected=mid.value,tuning=Tuning(),expectedColors=mid.tuning,automatic=true))
        assertEquals(Composition(base),port.config)
        ctrl.togglePause(120)
        assertFalse(ctrl.applyStep(fade,1,start){true})
        assertEquals(Composition(base),port.config)
    }

    @Test fun comparisonRestoresBothValuesAndConfirmsOnlyOnKeep() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        val start = Adjustment.from(ctrl.state.value.connection)!!
        assertTrue(ctrl.preview(red,135,start))
        assertEquals(135,port.config.factor)
        assertEquals(red,port.config.tuning)
        assertFalse(journal.approved(red))
        assertTrue(ctrl.endTrial(false))
        assertEquals(Composition(base),port.config)
        assertFalse(journal.hasPending)
        assertTrue(ctrl.preview(red,135,start))
        assertTrue(ctrl.endTrial(true))
        assertTrue(journal.approved(red))
        assertEquals(120,ctrl.state.value.previous)
        assertEquals(135,ctrl.state.value.confirmed)
        assertFalse(ctrl.preview(Tuning(),100,start))
        assertEquals(135,port.config.factor)
    }

    @Test fun pausePersistsAndDoesNotOverwriteExternalChange() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.apply(130))
        assertEquals(PauseResult.RESTORED,ctrl.togglePause(120))
        assertEquals(120,port.config.factor)
        assertFalse(ctrl.apply(110,automatic=true))
        val reopened = DisplayController(backgroundScope,{},{},journal){port}
        reopened.connect(Access.SYSTEM)
        assertTrue(reopened.paused.value)
        assertEquals(PauseResult.RESUMED,reopened.togglePause(120))
        assertEquals(130,port.config.factor)
        assertEquals(PauseResult.RESTORED,reopened.togglePause(120))
        port.config=Composition(base.copy(saturation=125))
        reopened.inspect()
        assertEquals(PauseResult.CHANGED,reopened.togglePause(120))
        assertEquals(125,port.config.factor)
        assertFalse(reopened.paused.value)
    }

    @Test fun pauseWithoutProofNeverWrites() = runTest {
        val port = Port()
        val ctrl = DisplayController(backgroundScope,{},{},Journal()){port}
        ctrl.connect(Access.SYSTEM)
        assertEquals(PauseResult.HELD,ctrl.togglePause(100))
        assertEquals(PauseResult.RESUMED,ctrl.togglePause(100))
        assertEquals(0,port.direct+port.matrices)
    }

    @Test fun gameQuickEditsKeepOneBaselineAcrossReopenAndRejectOldCommands() = runTest {
        val port = Port()
        val journal = Journal().apply { approve(red) }
        val ctrl = DisplayController(backgroundScope,{}, { error("must not change the selected profile") },journal){port}
        ctrl.connect(Access.SYSTEM)
        val start = Adjustment.from(ctrl.state.value.connection)!!
        assertTrue(ctrl.game(start,135,red,0,null))
        val first = ctrl.session.value!!
        assertEquals(135,port.config.factor)
        assertEquals(SessionMode.GAMING,first.mode)
        assertFalse(ctrl.apply(0,automatic=true))
        assertFalse(ctrl.preview(Tuning()))
        assertTrue(ctrl.game(first.restored!!,140,red,0,first))
        assertFalse(ctrl.game(first.restored,150,red,0,first))
        assertEquals(PauseResult.FAILED,ctrl.endSession(first))
        assertEquals(140,port.config.factor)
        assertEquals(start,ctrl.session.value!!.before)
        val next = DisplayController(backgroundScope,{},{},journal){port}
        next.connect(Access.SYSTEM)
        assertEquals(PauseResult.RESUMED,next.endSession(next.session.value!!))
        assertEquals(Composition(base),port.config)
        assertNull(journal.pause)
    }

    @Test fun hdrCanInterruptGameAndReturnsToTheRightSession() = runTest {
        val port = Port()
        val journal = Journal().apply { approve(red) }
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        val start = Adjustment.from(ctrl.state.value.connection)!!
        assertTrue(ctrl.game(start,132,red,0,null))
        val game = ctrl.session.value
        assertEquals(PauseResult.RESTORED,ctrl.protect(SessionMode.HDR,120))
        assertEquals(Composition(base),port.config)
        assertFalse(ctrl.apply(119))
        assertEquals(PauseResult.FAILED,ctrl.protect(SessionMode.HDR,120))
        assertEquals(PauseResult.RESUMED,ctrl.endSession(ctrl.session.value!!))
        assertEquals(game,ctrl.session.value)
        assertEquals(132,port.config.factor)
        assertEquals(red,port.config.tuning)
        assertEquals(PauseResult.RESUMED,ctrl.endSession(game!!))
        assertEquals(Composition(base),port.config)
    }

    @Test fun gameThatExpiredDuringHdrDoesNotRestart() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        val baseline = Adjustment.from(ctrl.state.value.connection)!!
        assertFalse(ctrl.game(baseline,131,Tuning(),1,null))
        assertTrue(ctrl.game(baseline,131,Tuning(),0,null))
        assertEquals(PauseResult.RESTORED,ctrl.protect(SessionMode.HDR,120))
        journal.pause = journal.pause!!.copy(until=1)
        val next = DisplayController(backgroundScope,{},{},journal){port}
        next.connect(Access.SYSTEM)
        assertEquals(PauseResult.RESUMED,next.endSession(next.session.value!!))
        assertNull(journal.pause)
        assertEquals(Composition(base),port.config)
    }

    @Test fun photographyPausesOnlyOurEffectsAndLeavesExternalEditsAlone() = runTest {
        val port = Port()
        val journal = Journal().apply { approve(red) }
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        assertEquals(PauseResult.HELD,ctrl.protect(SessionMode.PHOTO,100))
        assertEquals(0,port.direct+port.matrices)
        assertEquals(PauseResult.FAILED,ctrl.protect(SessionMode.HDR,100))
        assertEquals(PauseResult.RESUMED,ctrl.endSession(ctrl.session.value!!))
        assertTrue(ctrl.apply(139,tuning=red))
        assertEquals(PauseResult.RESTORED,ctrl.protect(SessionMode.PHOTO,120))
        assertEquals(Composition(base),port.config)
        val photo = ctrl.session.value!!
        assertFalse(ctrl.game(photo.restored!!,130,Tuning(),0,photo))
        port.config=Composition(base.copy(saturation=103))
        assertEquals(PauseResult.CHANGED,ctrl.endSession(photo))
        assertEquals(103,port.config.factor)
        assertFalse(ctrl.paused.value)
    }

    @Test fun shellRespectsRealLimitsAndPhotoRestoresRelativeSaturation() = runTest {
        val port = Port(2000)
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SHIZUKU)
        val before = Adjustment.from(ctrl.state.value.connection)!!
        assertFalse(ctrl.game(before,135,Tuning(),0,null))
        assertFalse(ctrl.game(before,96,red,0,null))
        assertTrue(ctrl.game(before,96,Tuning(),0,null))
        assertEquals(PauseResult.RESUMED,ctrl.endSession(ctrl.session.value!!))
        assertTrue(ctrl.apply(0))
        assertEquals(PauseResult.RESTORED,ctrl.protect(SessionMode.PHOTO,140))
        assertEquals(100,port.config.percent)
        assertEquals(PauseResult.RESUMED,ctrl.endSession(ctrl.session.value!!))
        assertEquals(0,port.config.percent)
        assertEquals(0,port.matrices+port.direct)
    }

    @Test fun hdrDoesNotClaimManualPauseOrOtherAccessAndCannotOverrideADisconnect() = runTest {
        val sys = Port()
        val root = Port(0)
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){ if(it==Access.ROOT) root else sys }
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.apply(130))
        assertEquals(PauseResult.RESTORED,ctrl.togglePause(120))
        assertEquals(PauseResult.FAILED,ctrl.protect(SessionMode.HDR,120))
        assertEquals(PauseResult.RESUMED,ctrl.togglePause(120))
        assertEquals(PauseResult.FAILED,ctrl.protect(SessionMode.HDR,120){false})
        assertEquals(PauseResult.RESTORED,ctrl.protect(SessionMode.HDR,120))
        val held = ctrl.session.value!!
        ctrl.disconnect()
        assertEquals(PauseResult.FAILED,ctrl.endSession(held))
        ctrl.connect(Access.ROOT)
        assertEquals(PauseResult.FAILED,ctrl.endSession(held))
        assertEquals(0,root.direct)
        ctrl.connect(Access.SYSTEM)
        assertEquals(PauseResult.RESUMED,ctrl.endSession(held))
        assertEquals(130,sys.config.factor)
    }

    @Test fun hdrRequiresLiveUnambiguousLayerState() {
        assertEquals(true,hdrPresence(sequenceOf("  mIsHdrLayerPresent=true  ")))
        assertEquals(false,hdrPresence(sequenceOf("hdrSdrRatio 1.7", " mIsHdrLayerPresent=false")))
        assertNull(hdrPresence(sequenceOf("numHdrLayers(1)", "HDR10+", "hdrSdrRatio 4.0")))
        assertNull(hdrPresence(sequenceOf("mIsHdrLayerPresent=true","mIsHdrLayerPresent=false")))
        assertNull(hdrPresence(sequenceOf("mIsHdrLayerPresent=unknown")))
        assertNull(hdrPresence(emptySequence()))
    }

    @Test fun stoppingTheMonitorCannotResumePhotographyOrARearmedWatch() = runTest {
        val port = Port()
        val ctrl = DisplayController(backgroundScope,{},{},Journal()){port}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.apply(108))
        assertEquals(PauseResult.RESTORED,ctrl.protect(SessionMode.PHOTO,120))
        ctrl.stopHdr { true }
        assertEquals(SessionMode.PHOTO,ctrl.session.value?.mode)
        ctrl.endSession(ctrl.session.value!!)
        assertEquals(PauseResult.RESTORED,ctrl.protect(SessionMode.HDR,120))
        ctrl.stopHdr { false }
        assertEquals(120,port.config.factor)
        assertEquals(PauseResult.RESUMED,ctrl.stopHdr { true })
        assertEquals(108,port.config.factor)
        assertNull(ctrl.session.value)
    }

    @Test fun noSessionWritesFromDemoOrAnUnapprovedMatrix() = runTest {
        val port=Port()
        val ctrl=DisplayController(backgroundScope,{},{},Journal()){if (it==Access.DEMO) Demo else port}
        ctrl.connect(Access.SYSTEM)
        val live = Adjustment.from(ctrl.state.value.connection)!!
        assertFalse(ctrl.game(live,127,red,0,null))
        assertEquals(Problem.REVIEW,ctrl.state.value.issue)
        ctrl.connect(Access.DEMO)
        assertFalse(ctrl.game(live,127,Tuning(),0,null))
        assertEquals(PauseResult.FAILED,ctrl.protect(SessionMode.PHOTO,120))
        assertEquals(PauseResult.FAILED,ctrl.protect(SessionMode.HDR,120))
        assertEquals(0,port.direct+port.matrices)
        assertFalse(ctrl.paused.value)
    }

    private inner class Port(val uid: Int = 1000, val method: Access = when (uid) {
        0 -> Access.ROOT
        2000 -> Access.SHIZUKU
        else -> Access.SYSTEM
    }): Transport, ColorPort {
        var config = Composition(base)
        var external: String? = null
        var app = 100
        var matrices = 0
        var direct = 0
        var shell = 0
        var zeroBottomRow = false
        var noStatus = false
        var ignored = false
        var deny = false
        var onSend: (() -> Unit)? = null
        var readsUntilFailure = -1
        var native = NativeColors(1,9,null)
        var extremeDimming = false
        private val strength get() = if (native.level != 16) 30 else if (extremeDimming) 100 else 35
        private val coefficients get() = if (extremeDimming) listOf(0f,-1.1f,1.1980144f)
            else listOf(-.4429953456f,-.2434077725f,.9809063061f)
        override suspend fun probe() = Connection(method,uid,true)
        override suspend fun read() = MatrixReader.read(query(ColorRequest.Screen))
        override suspend fun send(value: Int) {
            check(!deny)
            direct++
            config = config.copy(base=config.base.copy(saturation=value))
            onSend?.invoke()
        }
        override suspend fun matrix(values: List<Float>) {
            check(!deny)
            matrices++
            if (ignored) return
            val tuning = listOf(Tuning(),red,red.withContrast(110),Tuning(listOf(100,87,100,100)),
                Tuning(listOf(200,100,100,100))).single {
                it.affine(config.base.dim)==values
            }
            config=config.copy(tuning=tuning)
        }
        override suspend fun query(request: ColorRequest): String = when(request) {
            ColorRequest.Screen -> if (deny || --readsUntilFailure == 0) error("Read unavailable")
                else external ?: "colorTransformMatrix=[" + config.expected().mapIndexed { i,v ->
                    if (zeroBottomRow && i==15 && config.percent<100) 0f else v
                }.chunked(4)
                .joinToString("") { row -> row.joinToString(",","[","]") { String.format(Locale.US,"%.3f",it) } } + "]"
            ColorRequest.Help -> "set-saturation LEVEL\nset-layer-saturation LEVEL CALLER_PACKAGE TARGET_PACKAGE"
            ColorRequest.Mode -> "0"
            is ColorRequest.Coefficients -> coefficients.joinToString(" ")
            is ColorRequest.Setting -> {
                val args=request.args
                val key=DisplaySetting.entries.single { it.key == args[5] }
                check(!deny)
                if (args[3] == "get") native[key]?.toString() ?: "null" else {
                    val n=args.getOrNull(6)?.toInt()
                    native=when(key) {
                        DisplaySetting.LEVEL -> native.copy(level=n)
                        DisplaySetting.DIM -> native.copy(dim=n)
                        DisplaySetting.INVERSION -> native.copy(inversion=n)
                        DisplaySetting.VIVIDNESS -> native.copy(vivid=n)
                        DisplaySetting.ADAPTIVE -> native.copy(adaptive=n)
                        DisplaySetting.COMFORT -> native.copy(comfort=n)
                    }
                    val dim=when {
                        !native.enabled -> 1f
                        native.level == 16 -> dimFactor(strength,coefficients)!!
                        else -> base.dim
                    }
                    config=config.copy(base=config.base.copy(dim=dim),androidInversion=native.inverted)
                    ""
                }
            }
            ColorRequest.Report -> "Global saturation:\n    "+
                (if (noStatus) "Not available" else "Activated: "+(config.percent<100))+
                "\nApp Saturation:\n    my.target:\n        0:\n            mSaturationLevels: {"+
                (if (app==100) "" else "app.spectra="+app)+"}\nReduce bright colors:\n    Activated: "+native.enabled+
                "\n    mStrength = "+strength+"\n"
            is ColorRequest.Relative -> {
                shell++
                config=config.copy(percent=request.args.last().toInt())
                ""
            }
            is ColorRequest.Layer -> {
                assertEquals("my.target",request.args.last())
                app = request.args[3].toInt()
                ""
            }
        }
    }

    @Test fun helpCanReturnUsageWithNonzeroExitButWritesCannot() {
        val help = "  set-saturation LEVEL\n    set-layer-saturation LEVEL CALLER_PACKAGE TARGET_PACKAGE\n"
        val result = checkedOutput(ColorRequest.Help.args,255,help,"")
        assertTrue(result.startsWith("set-saturation "))
        assertTrue(result.contains("set-layer-saturation "))
        assertEquals(result,checkedOutput(ColorRequest.Help.args,255,"",help))
        assertEquals("",checkedOutput(ColorRequest.Help.args,1,"","Permission denied"))
        assertTrue(runCatching { checkedOutput(ColorRequest.Relative(95).args,255,help,"") }.isFailure)
        assertTrue(runCatching { checkedOutput(ColorRequest.Layer("org.example",60).args,0,"","refused") }.isFailure)
    }

    @Test fun physicalReadbackAndOffsets() {
        val starting = "colorTransformMatrix=[[1.005,-0.124,-0.012,0.000][-0.037,0.917,-0.012,0.000][-0.037,-0.124,1.029,0.000][0.000,0.000,0.000,1.000]]"
        val atMax = "colorTransformMatrix=[[2.009,-0.248,-0.025,-0.434][-0.074,1.835,-0.025,-0.434][-0.074,-0.248,2.058,-0.434][0.000,0.000,0.000,1.000]]"
        val reduced = "colorTransformMatrix=[[0.965,-0.087,-0.009,0.000][-0.025,0.903,-0.009,0.000][-0.025,-0.087,0.981,0.000][0.000,0.000,0.000,1.000]]"
        assertTrue(Composition(base).matches(MatrixReader.raw(starting)))
        assertTrue(Composition(base,percent=95).matches(MatrixReader.raw(reduced)))
        val max = Tuning(listOf(200,100,100,100))
        assertTrue(Composition(base,max).matches(MatrixReader.raw(atMax)))
        assertFalse(Composition(base,max).matches(MatrixReader.raw(atMax+"\n"+starting)))
        assertEquals(Problem.FILTER,MatrixReader.read(atMax).problem)
        assertFalse(Tuning(listOf(0,100,100,100)).readable())
        assertFalse(Tuning(listOf(100,0,0,0)).readable())
        val args=matrixArgs(max.affine(base.dim)).toList()
        assertEquals(listOf("/system/bin/service","call","SurfaceFlinger","1015","i32","1"),args.take(6))
        val wire=args.drop(6).chunked(2).map { assertEquals("f",it.first()); it[1].toFloat() }
        assertEquals(listOf(0f,0f,0f,1f),listOf(wire[3],wire[7],wire[11],wire[15]))
        assertEquals(-.4340072f,wire[12],.000001f)
    }

    @Test fun channelsChangeOnlyTheirOwnRow() {
        val original=Composition(base).expected()
        for (c in 0..2) for (value in 0..200) {
            val t=Tuning(listOf(100,100,100,100).toMutableList().apply { set(1+c,value) })
            val output=Composition(base,t).expected()
            for(i in 0..15) assertEquals(original[i]*(if (i/4==c) value/100f else 1f),output[i],.000001f)
        }
    }

    @Test fun allShellPositionsStayWithinTheBase() {
        for (limit in 0..200) for (n in 0..200) {
            val snapped=RelativeSaturation.snap(n,limit)
            assertTrue(snapped in 0..limit)
            assertEquals(snapped,RelativeSaturation.snap(snapped,limit))
            if (snapped<limit) assertTrue(RelativeSaturation.step(snapped,limit,1)>snapped)
            if (snapped>0) assertTrue(RelativeSaturation.step(snapped,limit,-1)<snapped)
        }
        assertEquals(114,RelativeSaturation.snap(114,120))
        assertEquals(102,RelativeSaturation.step(100,200,1))
        assertEquals(0,RelativeSaturation.snap(10,0))
    }

    @Test fun roundTripsAndValidation() {
        val p=Profile("special","Colors",120,tuning=red)
        val catalog=Catalog(listOf(p),standard=null)
        assertEquals(catalog,Json.catalog(Json.encode(catalog)))
        val record=Composition(base,red)
        assertEquals(record,Json.composition(Json.composition(record)))
        assertTrue(runCatching { ColorRequest.Layer("my.target; echo",60) }.isFailure)
        assertTrue(runCatching { ColorRequest.Relative(101) }.isFailure)
        assertTrue(runCatching { Tuning(mix=List(9) { Float.NaN }) }.isFailure)
        val users="App Saturation:\n    pkg:\n        10:\n            mSaturationLevels: {another=2, app.spectra=90}\n        0:\n            mSaturationLevels: {other=50}"
        assertEquals(mapOf("pkg" to 90),TintReport.parse(users,10).layers)
        assertTrue(TintReport.parse(users,0).layers.isEmpty())
    }

    @Test fun nativeReductionWithZeroBottomRowRestoresAfterReconnection() = runTest {
        val port = Port(2000).apply { noStatus=true; zeroBottomRow=true }
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SHIZUKU)
        assertTrue(ctrl.apply(0,expected=120,automatic=true))
        assertEquals(0,ctrl.state.value.identified)
        ctrl.connect(Access.SHIZUKU)
        assertTrue(ctrl.apply(54,expected=0,automatic=true))
        assertEquals(45,port.config.percent)
        assertTrue(ctrl.apply(120,expected=54,automatic=true))
        assertNull(journal.owned)
        assertEquals(100,port.config.percent)
        // Once the native service has returned to 100%, its next reduction can end in 1.
        port.zeroBottomRow=false
        assertTrue(ctrl.apply(0,expected=120,automatic=true))
        assertTrue(ctrl.apply(120,expected=0,automatic=true))
        assertEquals(5,port.shell)
    }

    @Test fun zeroBottomRowCannotAuthorizeAnotherTransform() = runTest {
        val raw = listOf(.231,.715,.072,0.0,.231,.715,.072,0.0,.231,.715,.072,0.0,0.0,0.0,0.0,0.0)
        val zero = Composition(DisplayBase(100,1f),percent=0)
        assertTrue(zero.matches(raw))
        assertFalse(zero.matches(raw.toMutableList().apply { set(2,.082) }))
        assertFalse(zero.matches(raw.toMutableList().apply { set(15,.5) }))
        assertFalse(Composition(DisplayBase(100,1f)).matches(List(16) { if (it in listOf(0,5,10)) 1.0 else 0.0 }))
        assertFalse(TintReport(false,-1,emptyMap()).confirms(zero,raw))
        val port = Port(2000).apply { noStatus=true; zeroBottomRow=true; config=config.copy(percent=0) }
        val ctrl = DisplayController(backgroundScope,{},{},Journal()){port}
        ctrl.connect(Access.SHIZUKU)
        assertNull(ctrl.state.value.identified)
        assertFalse(ctrl.apply(100,automatic=true))
        assertEquals(0,port.shell)
    }

    @Test fun shellOwnershipAndApps() = runTest {
        val port = Port(2000)
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.AUTO)
        assertEquals(120,ctrl.state.value.colors.shellMax)
        assertFalse(ctrl.apply(121))
        assertTrue(ctrl.apply(114))
        assertEquals(95,port.config.percent)
        assertEquals(0,port.direct)
        assertFalse(ctrl.preview(red))
        assertTrue(ctrl.setLayer("my.target",60))
        assertEquals(60,ctrl.state.value.colors.layers["my.target"])
        assertEquals(114,ctrl.state.value.current)
        assertTrue(ctrl.setLayer("my.target",100))
        ctrl.connect(Access.AUTO)
        assertEquals(120,ctrl.state.value.colors.shellMax)
        assertTrue(ctrl.apply(120))
        assertNull(journal.owned)
        assertEquals(0,port.matrices)
    }

    @Test fun nativeFiltersRestoreRawSettingsAndPreserveShellSaturation() = runTest {
        val port = Port(2000)
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SHIZUKU)
        val original = NativeColors(1,9,null)
        val test = NativeColors(1,16,1)
        assertEquals(original,ctrl.state.value.colors.native)
        assertTrue(ctrl.apply(96))
        assertTrue(ctrl.previewNative(test))
        assertEquals(test,port.native)
        assertEquals(80,port.config.percent)
        assertTrue(port.config.androidInversion)
        assertFalse(ctrl.apply(120))
        advanceTimeBy(13000)
        assertEquals(original,port.native)
        assertEquals(Composition(base,percent=80),port.config)
        assertNull(journal.pendingNative)
        assertTrue(ctrl.previewNative(test))
        assertTrue(ctrl.endTrial(true))
        ctrl.connect(Access.AUTO)
        assertEquals(test,ctrl.state.value.colors.native)
        assertEquals(96,ctrl.state.value.identified)
        assertTrue(ctrl.apply(120))
        ctrl.connect(Access.AUTO)
        assertEquals(120,ctrl.state.value.identified)
        assertTrue(ctrl.previewNative(original))
        assertTrue(ctrl.endTrial(true))
        assertEquals(Composition(base),port.config)
        assertEquals(0,port.matrices)
    }

    @Test fun excessiveEffectiveDimmingIsUndoneEvenWhenTheSliderLooksSafe() = runTest {
        val port = Port(2000).apply { extremeDimming = true }
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SHIZUKU)
        val before = port.native
        assertFalse(ctrl.previewNative(before.copy(level=16)))
        assertEquals(Problem.UNSAFE,ctrl.state.value.issue)
        assertEquals(before,port.native)
        assertEquals(Composition(base),port.config)
        assertFalse(journal.hasPending)
    }

    @Test fun panelSettingsRequireAnExistingKeyAndRestoreOnTimeout() = runTest {
        val port = Port(2000)
        val ctrl = DisplayController(backgroundScope,{},{},Journal()){port}
        ctrl.connect(Access.AUTO)
        assertFalse(ctrl.previewNative(port.native.copy(vivid=2)))
        val original=NativeColors(1,9,null,1,0,0)
        port.native=original
        ctrl.connect(Access.AUTO)
        val proposed=original.copy(vivid=2,adaptive=1,comfort=1)
        assertTrue(ctrl.previewNative(proposed))
        assertEquals(proposed,port.native)
        advanceTimeBy(13000)
        assertEquals(original,port.native)
        assertEquals("system",DisplaySetting.VIVIDNESS.arguments(0,true,1)[4])
        assertTrue(runCatching { DisplaySetting.ADAPTIVE.arguments(0,true,null) }.isFailure)
    }

    @Test fun interruptedNativeTrialAndExternalChanges() = runTest {
        val port = Port(2000)
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.AUTO)
        val before = port.native
        assertTrue(ctrl.previewNative(before.copy(dim=0)))
        ctrl.disconnect()
        ctrl.connect(Access.AUTO)
        assertEquals(before,port.native)
        assertNull(journal.pendingNative)
        assertTrue(ctrl.previewNative(before.copy(level=16,inversion=1)))
        port.native=port.native.copy(level=50)
        assertFalse(ctrl.endTrial(false))
        assertEquals(50,port.native.level)
        assertNull(port.native.inversion)
        assertEquals(Problem.EXTERNAL,ctrl.state.value.issue)
    }

    @Test fun timeoutConfirmationRestartAndIndependentSaturation() = runTest {
        val p=Port()
        val j=Journal()
        val ctrl=DisplayController(backgroundScope,{},{},j){p}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.preview(red))
        assertEquals(red,p.config.tuning)
        advanceTimeBy(13000)
        assertEquals(Composition(base),p.config)
        assertNull(j.trialBase)
        assertTrue(ctrl.preview(red))
        assertTrue(ctrl.endTrial(true))
        assertTrue(ctrl.apply(135))
        assertEquals(red,p.config.tuning)
        val other=DisplayController(backgroundScope,{},{},j){p}
        other.connect(Access.AUTO)
        assertEquals(135,other.state.value.identified)
        assertEquals(red,other.state.value.colors.tuning)
        assertTrue(other.preview(Tuning()))
        assertTrue(other.endTrial(true))
        assertEquals(135,p.config.factor)
        assertNull(j.owned)
    }

    @Test fun diagnosticsLeaveConfirmedColorsAndPendingRecoveryAlone() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.preview(red))
        assertFalse(ctrl.inspect())
        assertTrue(ctrl.endTrial(true))
        val before = port.config
        val count = port.matrices
        port.readsUntilFailure = 1
        assertTrue(ctrl.inspect())
        assertTrue(ctrl.events.value.any { it.kind == EventKind.READ_RECOVERED })
        assertEquals(red,ctrl.state.value.colors.tuning)
        assertEquals(Check.UNTESTED,ctrl.state.value.capabilities(true).write)
        assertEquals(before,journal.owned)
        assertEquals(before,port.config)
        assertEquals(count,port.matrices)
        assertEquals(0,port.direct)

        val shell = Port(2000)
        val store = Journal()
        val shellCtrl = DisplayController(backgroundScope,{},{},store){shell}
        shellCtrl.connect(Access.SHIZUKU)
        val pending = NativeTrial(shell.native.copy(level=16),shell.native,shell.config)
        store.pendingNative = pending
        shell.readsUntilFailure = 1
        assertFalse(shellCtrl.inspect())
        assertFalse(shellCtrl.events.value.any { it.kind == EventKind.READ_RETRY })
        assertTrue(shellCtrl.inspect())
        assertEquals(pending,store.pendingNative)
        assertEquals(pending.test,shell.native)
        assertEquals(0,shell.shell)
    }

    @Test fun liveEditsRefreshTheTimerAndCancelToTheOriginalColors() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.preview(red))
        assertTrue(ctrl.endTrial(true))
        val initial = port.config
        val contrast = Tuning(listOf(200,100,100,100))
        assertTrue(ctrl.preview(contrast))
        advanceTimeBy(11000)
        assertTrue(ctrl.preview(Tuning()))
        assertEquals(12,ctrl.state.value.trialSeconds)
        advanceTimeBy(2000)
        assertTrue(port.config.tuning.neutral)
        advanceTimeBy(11000)
        assertEquals(initial,port.config)
        assertNull(journal.trialBase)
        assertTrue(ctrl.preview(Tuning()))
        assertTrue(ctrl.preview(contrast))
        assertTrue(ctrl.endTrial(false))
        assertEquals(initial,port.config)
        assertFalse(journal.approved(contrast))
        assertEquals(0,port.direct)
    }

    @Test fun interruptedResetRestoresPreviouslyConfirmedColors() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.AUTO)
        assertTrue(ctrl.preview(red))
        assertTrue(ctrl.endTrial(true))
        assertTrue(ctrl.preview(Tuning()))
        assertTrue(port.config.tuning.neutral)
        ctrl.disconnect()
        ctrl.connect(Access.AUTO)
        assertEquals(red,port.config.tuning)
        assertEquals(red,ctrl.state.value.colors.tuning)
        assertNull(journal.trialBase)
    }

    @Test fun foreignMatrixWinsAndNoAdoptionOfExternalShellFilter() = runTest {
        val p=Port()
        val ctrl=DisplayController(backgroundScope,{},{},Journal()){p}
        ctrl.connect(Access.AUTO)
        assertTrue(ctrl.preview(red))
        p.external="colorTransformMatrix=[[.4,-1,-.2,1][-.5,-.2,-.2,1][-.6,-1,.7,1][0,0,0,1]]"
        assertFalse(ctrl.endTrial(false))
        assertEquals(1,p.matrices)
        val foreign=Port(2000).also { it.config=Composition(base,percent=95) }
        val shell=DisplayController(backgroundScope,{},{},Journal()){foreign}
        shell.connect(Access.AUTO)
        assertFalse(shell.apply(90))
        assertEquals(0,foreign.shell)
    }

    @Test fun rejectUnverifiedAndUnapprovedColors() = runTest {
        val p=Port()
        val j=Journal()
        val ctrl=DisplayController(backgroundScope,{},{},j){p}
        ctrl.connect(Access.AUTO)
        assertFalse(ctrl.apply(130,tuning=red))
        assertEquals(0,p.direct)
        p.ignored=true
        assertFalse(ctrl.preview(red))
        assertNull(j.owned)
        assertEquals(Composition(base),p.config)
        p.ignored=false
        assertTrue(ctrl.preview(red))
        val recovered=DisplayController(backgroundScope,{},{},j){p}
        recovered.connect(Access.AUTO)
        assertEquals(Composition(base),p.config)
        assertNull(j.trialBase)
    }

    @Test fun failedFinalReadRestoresBothPartsAndDoesNotSaveTheProfile() = runTest {
        val p = Port()
        val j = Journal().apply { approve(red) }
        val saved = mutableListOf<String>()
        val ctrl = DisplayController(backgroundScope,{},{ saved += it },j){p}
        ctrl.connect(Access.AUTO)
        p.onSend = { p.onSend=null; p.readsUntilFailure=2 }
        assertFalse(ctrl.apply(145,"profile",tuning=red))
        assertEquals(2,p.direct)
        assertEquals(2,p.matrices)
        assertEquals(Composition(base),p.config)
        assertEquals(120,ctrl.state.value.identified)
        assertNull(ctrl.state.value.previous)
        assertNull(ctrl.state.value.confirmed)
        assertTrue(saved.isEmpty())
        assertFalse(j.hasPending)
    }

    @Test fun interruptedProfileRecoversEvenWhenTheTargetWasNeutral() = runTest {
        val p = Port()
        val j = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},j){p}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.preview(red))
        assertTrue(ctrl.endTrial(true))
        val original = p.config
        p.onSend = { p.onSend=null; p.deny=true }
        assertFalse(ctrl.apply(140,"profile",tuning=Tuning()))
        assertTrue(j.hasPending)
        assertFalse(ctrl.apply(100))
        assertEquals(140,p.config.factor)
        p.deny=false
        val restarted = DisplayController(backgroundScope,{},{},j){p}
        restarted.connect(Access.SYSTEM,recoveryOnly=true)
        assertFalse(j.hasPending)
        assertEquals(original,p.config)
        assertEquals(original,j.owned)
        assertEquals(120,restarted.state.value.identified)
    }

    @Test fun failedRecoveryDefersUntilAccessReturnsAndIgnoresStaleAlarms() = runTest {
        val p = Port()
        val j = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},j){p}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.preview(red))
        ctrl.connect(Access.SYSTEM,recoveryOnly=true)
        assertEquals(red,p.config.tuning)
        p.deny=true
        advanceTimeBy(13000)
        assertTrue(j.hasPending)
        assertTrue(ctrl.state.value.connection.recoveryPending)
        assertFalse(ctrl.state.value.connection.usable)
        assertFalse(ctrl.preview(Tuning()))
        p.deny=false
        ctrl.connect(Access.SYSTEM,recoveryOnly=true)
        assertFalse(j.hasPending)
        assertFalse(ctrl.state.value.connection.recoveryPending)
        assertEquals(Composition(base),p.config)
        assertTrue(ctrl.preview(red))
        assertTrue(ctrl.endTrial(true))
        ctrl.connect(Access.SYSTEM,recoveryOnly=true)
        assertEquals(red,p.config.tuning)
    }

    @Test fun recoveryRequiresTheOriginalMethodAndUidEvenWhenTheMatrixMatches() = runTest {
        val port = Port()
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){port}
        ctrl.connect(Access.AUTO)
        assertTrue(ctrl.preview(red))
        ctrl.disconnect()
        assertEquals(RecoveryAccess(Access.SYSTEM,1000), journal.recoveryAccess)
        for (different in listOf(Port(2000),Port(1000,Access.SHIZUKU),Port(1001,Access.SYSTEM))) {
            different.config = port.config
            val other = DisplayController(backgroundScope,{},{},journal){different}
            other.connect(Access.AUTO,recoveryOnly = true)
            assertTrue(other.state.value.connection.recoveryPending)
            assertEquals(0,different.matrices)
            assertTrue(journal.hasPending)
        }
        ctrl.connect(Access.AUTO,recoveryOnly = true)
        assertEquals(Composition(base),port.config)
        assertFalse(journal.hasPending)
    }

    @Test fun autoRecoversRootTransactionThroughTheRecordedRoute() = runTest {
        val root = Port(0)
        val journal = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},journal){root}
        ctrl.connect(Access.ROOT)
        assertTrue(ctrl.preview(red))
        ctrl.disconnect()
        assertEquals(RecoveryAccess(Access.ROOT,0),journal.recoveryAccess)
        val routes = mutableListOf<Access>()
        val next = DisplayController(backgroundScope,{},{},journal){ mode ->
            routes += mode
            if (mode == Access.ROOT) root else Port(2000)
        }
        next.connect(Access.AUTO,recoveryOnly = true)
        assertEquals(listOf(Access.ROOT),routes)
        assertFalse(journal.hasPending)
        assertEquals(Composition(base),root.config)
    }

    @Test fun restartAtEitherStepOfProfileWriteRestoresBoth() = runTest {
        val original = Composition(base)
        val target = Composition(base.copy(saturation=145),red)
        val change = DisplayChange(original,original,target)
        for (observed in listOf(original,change.intermediate,target)) {
            val p = Port().apply { config=observed }
            val j = Journal().apply { pendingChange=change; owned=target }
            DisplayController(backgroundScope,{},{},j){p}.connect(Access.SYSTEM)
            assertEquals(original,p.config)
            assertFalse(j.hasPending)
            assertNull(j.owned)
        }
    }

    @Test fun neverRollBackOverAnExternalSetting() = runTest {
        val p = Port()
        val j = Journal().apply { approve(red) }
        val ctrl = DisplayController(backgroundScope,{},{},j){p}
        ctrl.connect(Access.SYSTEM)
        val changed = Composition(base.copy(saturation=102))
        p.onSend = { p.config=changed }
        assertFalse(ctrl.apply(140,"profile",tuning=red))
        assertEquals(1,p.matrices)
        assertEquals(1,p.direct)
        assertEquals(changed,p.config)
        assertFalse(j.hasPending)
    }

    @Test fun externalMatrixChangeClearsActiveProfileAtSameSaturation() = runTest {
        val p = Port()
        val j = Journal().apply { approve(red) }
        val ctrl = DisplayController(backgroundScope,{},{},j){p}
        ctrl.connect(Access.SYSTEM)
        assertTrue(ctrl.apply(120,"profile",tuning=red))
        assertEquals("profile",ctrl.state.value.active)
        p.config=Composition(base)
        assertTrue(ctrl.inspect())
        assertNull(ctrl.state.value.active)
        assertEquals(1,p.matrices)
        assertEquals(red,j.owned?.tuning)
        assertFalse(j.hasPending)
    }

    @Test fun nativeAccessLostAtTimeoutIsRecoverableAcrossProcesses() = runTest {
        val p = Port(2000)
        val j = Journal()
        val ctrl = DisplayController(backgroundScope,{},{},j){p}
        ctrl.connect(Access.SHIZUKU)
        val original = p.native
        assertTrue(ctrl.previewNative(original.copy(level=16,inversion=1)))
        assertEquals(RecoveryAccess(Access.SHIZUKU,2000),j.recoveryAccess)
        p.deny=true
        advanceTimeBy(13000)
        assertTrue(j.hasPending)
        p.deny=false
        val other = Port(2000,Access.SYSTEM).also { it.native = p.native }
        DisplayController(backgroundScope,{},{},j){other}.connect(Access.AUTO,recoveryOnly=true)
        assertEquals(p.native,other.native)
        assertTrue(j.hasPending)
        DisplayController(backgroundScope,{},{},j){p}.connect(Access.SHIZUKU,recoveryOnly=true)
        assertEquals(original,p.native)
        assertFalse(j.hasPending)
    }

    @Test fun assessmentIncludesCurrentDisplayAndPermitsReset() {
        val low = Tuning().withContrast(20)
        assertTrue(low.readable())
        assertFalse(low.readable(DisplayBase(165,.45f)))
        assertTrue(Tuning().readable(DisplayBase(0,.1f)))
        for (n in listOf(0,100,200)) {
            val dim = DisplayBase(n,.868f)
            assertTrue(red.readable(dim))
            assertTrue(Composition(dim,androidInversion=true).readable())
        }
    }
}
