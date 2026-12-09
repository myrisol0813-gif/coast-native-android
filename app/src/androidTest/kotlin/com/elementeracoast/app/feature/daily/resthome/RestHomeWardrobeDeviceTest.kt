package com.elementeracoast.app.feature.daily.resthome

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.elementeracoast.app.core.local.FileLocalPersistence
import com.elementeracoast.app.core.local.NativeWorkspace
import com.elementeracoast.app.core.model.RestHomeContract
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs only on a fresh CI emulator using the ordinary product UI, not a
 * validation activity, preseeded household, test edition, or real account. */
@RunWith(AndroidJUnit4::class)
class RestHomeWardrobeDeviceTest {
    @Test fun actualWardrobeSaveReopenCancel(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        assertEquals("com.elementeracoast.app",context.packageName)
        assertTrue(NativeWorkspace.select(context,true))
        NativeWorkspace.initialize(context)
        val art=RestHomeArtwork(context)
        val store=RestHomeHouseholds.production(context,art.catalog)
        runBlocking{assertNull("fresh synthetic workspace required; never clear existing data",store.read())}
        val device=UiDevice.getInstance(inst)
        fun await(label:String,description:Boolean=false,seconds:Long=90):UiObject2{
            val end=SystemClock.elapsedRealtime()+seconds*1000
            while(SystemClock.elapsedRealtime()<end){
                val found=device.findObject(if(description)By.desc(label)else By.text(label))
                if(found!=null&&found.visibleBounds.width()>0&&found.visibleBounds.height()>0)return found
                SystemClock.sleep(200)
            }
            error("control_missing: "+label)
        }
        fun stateOf(label:String,node:android.view.accessibility.AccessibilityNodeInfo?):String?{
            if(node==null)return null
            if(node.contentDescription?.toString()==label)return node.stateDescription?.toString()
            for(i in 0 until node.childCount)stateOf(label,node.getChild(i))?.let{return it}
            return null
        }
        fun state(label:String,expected:String){
            val end=SystemClock.elapsedRealtime()+90_000
            while(SystemClock.elapsedRealtime()<end){
                if(stateOf(label,inst.uiAutomation.rootInActiveWindow)?.contains(expected)==true)return
                SystemClock.sleep(200)
            }
            error("state_missing: "+label+" "+expected)
        }
        fun openHome(){
            val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            await("打开侧边栏",true).click()
            await("海岸日报").click()
            val listSelector=By.res("daily_home_list")
            val cardSelector=By.res("daily_rest_home_entry").clickable(true).enabled(true)
            val end=SystemClock.elapsedRealtime()+90_000
            var swipes=0
            while(SystemClock.elapsedRealtime()<end){
                val list=device.findObjects(listSelector).singleOrNull()
                if(list!=null&&list.visibleBounds.width()>0&&list.visibleBounds.height()>0){
                    val bounds=list.visibleBounds
                    val cards=device.findObjects(cardSelector).filter{card->
                        val r=card.visibleBounds
                        r.width()>0&&r.height()>0&&bounds.contains(r.centerX(),r.centerY())
                    }
                    if(cards.size==1){
                        cards.single().click()
                        await("返回海岸日报",true)
                        await("休憩箱状态",true)
                        return
                    }
                    if(list.isScrollable&&swipes<8){
                        device.swipe(bounds.centerX(),bounds.top+bounds.height()*4/5,bounds.centerX(),bounds.top+bounds.height()/3,20)
                        swipes++
                    }
                }
                SystemClock.sleep(300)
            }
            // Fixed structural diagnostics only; never dump a personal screen or text.
            error("rest_home_entry_missing home="+device.findObjects(listSelector).size+
                " tagged="+device.findObjects(By.res("daily_rest_home_entry")).size+
                " clickable="+device.findObjects(cardSelector).size+" swipes="+swipes)
        }
        // Panel changes reset to the first keyed row. Scroll forward through
        // the actual lazy list rather than oscillating raw screen gestures.
        fun option(label:String,tag:String?=null){
            val selector=if(tag==null)By.text(label)else By.res(tag).enabled(true).clickable(true)
            repeat(12){
                val panel=await("衣帽间选项",true,5)
                val b=panel.visibleBounds
                val target=device.findObjects(selector).singleOrNull{node->
                    val r=node.visibleBounds;r.width()>0&&r.height()>0&&b.contains(r.centerX(),r.centerY())
                }
                if(target!=null){target.click();return}
                if(!panel.isScrollable||!panel.scroll(androidx.test.uiautomator.Direction.DOWN,.65f)) {
                    // scroll returning false may have revealed the last item
                    val final=device.findObjects(selector).singleOrNull{node->
                        val r=node.visibleBounds;r.width()>0&&r.height()>0&&b.contains(r.centerX(),r.centerY())
                    }
                    if(final!=null){final.click();return}
                    error("wardrobe_option_missing: "+label+" state="+stateOf("衣帽间选项",inst.uiAutomation.rootInActiveWindow)+" text="+device.findObjects(By.text(label)).size+" tag="+(tag?.let{device.findObjects(By.res(it)).size}?:0))
                }
                device.waitForIdle()
            }
            error("wardrobe_option_missing: "+label+" exceeded keyed list traversal")
        }
        openHome()
        state("休憩箱状态","household=empty")
        await("动物形象").click()
        state("衣帽间预览","ready:wolf:idle")
        option("复制","rest_wardrobe_copy")
        state("衣帽间选项","panel=body;selected=unbound;role=model;count=3")
        option("绑定到模型形象","rest_wardrobe_bind")
        state("衣帽间选项","selected=bound;role=model;count=3")
        await("配色").click()
        option("预设配色：原色")
        await("金色").click()
        state("衣帽间预览","palette=gold")
        await("配饰").click()
        option("眼镜：无")
        await("圆框").click()
        state("衣帽间预览","glasses=round")
        await("保存形象库").click()
        state("休憩箱状态","household=saved")
        state("休憩箱画面 living","actors=0")
        val saved=runBlocking{requireNotNull(store.read())}
        assertEquals(1,saved.revision)
        assertEquals(3,saved.appearances.size)
        val current=saved.appearances.single{it.id==saved.bindings.getValue("model")}
        assertEquals("gold",current.palette)
        assertEquals("round",current.glasses)
        assertTrue(current.name.endsWith(" 副本"))
        assertNotEquals(saved.bindings.getValue("human"),saved.bindings.getValue("model"))
        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R54_NATIVE_WARDROBE_BOUND_SAVED_OK")})
        // Recreate the activity and construct a fresh disk store, then read
        // via the actual page. No fabricated successful save or UI fixture.
        openHome()
        state("休憩箱状态","household=saved")
        state("休憩箱画面 living","actors=0")
        val fresh=FileLocalPersistence(File(context.noBackupFilesDir,"coast-local-v1"))
        assertEquals(saved,RestHomeContract.decode(art.catalog,fresh.get(RestHomeHouseholds.KEY)))
        await("动物形象").click()
        state("衣帽间预览","palette=gold")
        state("衣帽间预览","glasses=round")
        option("新建","rest_wardrobe_new")
        await("取消试装").click()
        state("休憩箱状态","household=saved")
        assertEquals(saved,runBlocking{store.read()})
        assertEquals(saved,RestHomeContract.decode(art.catalog,fresh.get(RestHomeHouseholds.KEY)))
        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R54_NATIVE_WARDROBE_REOPEN_CANCEL_OK")})

        // Continue on this same fresh synthetic workspace. Enable the human
        // role through the real wardrobe, then use the normal authorized
        // tool session to create an actual model event (no network/provider).
        await("动物形象").click()
        await("显示我").click()
        await("保存形象库").click()
        state("休憩箱状态","household=saved")
        val persistence=NativeWorkspace.persistence(context)
        val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
        val cid="r50-synthetic-source";val model="local:fixture/model"
        assertTrue(cache.conversations().none{it.id==cid})
        cache.putConversations(cache.conversations()+com.elementeracoast.app.core.remote.RemoteConversation(cid,"R50 Synthetic source"))
        val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
        val entry=com.elementeracoast.app.core.remote.RemoteTurn("r50-entry",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r50-user-entry","R50 exact original message"),com.elementeracoast.app.core.remote.RemoteVariant("r50-user-other","R50 alternate message"))))
        val base=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry))
        cache.putHistory(cid,base)
        val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
        assertNull(journal.archive())
        journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
        fun session(tid:String)=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,cid,tid,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
        val entered=session(entry.id).execute("r50-enter","rest_home_write_note","""{"kind":"enter","body":"R50 exact source note","reason":"fixture","emotion":"calm","energy":"low"}""")
        assertTrue(entered.output,entered.ok)
        val turn=com.elementeracoast.app.core.remote.RemoteTurn("r50-action",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r50-action-user","R50 fixture action"))))
        val history=base.copy(turns=listOf(entry.copy(user=entry.user.copy(active=1)),turn))
        cache.putHistory(cid,history)
        val action=session(turn.id).execute("r50-anchor","rest_home_anchor","""{"action":"use","room":"bedroom","layout_revision":0,"instance_id":"bedroom:bedroom-bed","anchor_id":"sleep-right"}""")
        assertTrue(action.output,action.ok)
        openHome()
        state("休憩箱画面 living","actors=1")
        state("休憩箱画面 living","human=")
        await("书房").click()
        state("休憩箱画面 study","actors=1")
        state("休憩箱画面 study","human=")
        await("卧室").click()
        state("休憩箱画面 bedroom","actors=2")
        state("休憩箱画面 bedroom","model=bedroom:bedroom-bed/sleep-right")
        state("休憩箱画面 bedroom","human=bedroom:bedroom-bed/sleep-left")
        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R54_NATIVE_LIVE_ANCHOR_THREE_ROOMS_OK")})
        await("札记与设置").click()
        await("R50 exact source note")
        await("回到原消息").click()
        await("R50 exact original message")
        // Preview must not change canonical active variant or create a reply.
        val canonical=requireNotNull(cache.history(cid))
        assertEquals("r50-user-other",canonical.turns.first{it.id==entry.id}.user.variants[canonical.turns.first{it.id==entry.id}.user.active].id)
        assertEquals(history.turns,canonical.turns)
        await("结束原文预览").click()
        await("R50 alternate message")
        assertEquals(history.turns,requireNotNull(cache.history(cid)).turns)
        openHome()
        state("休憩箱状态","household=saved")
        await("卧室").click()
        state("休憩箱画面 bedroom","model=bedroom:bedroom-bed/sleep-right")
        assertEquals(history.turns,requireNotNull(cache.history(cid)).turns)
    }
    @Test fun actualIndependentFrozenAnchorAndExcerptPreview(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        assertEquals("com.elementeracoast.app",context.packageName)
        assertTrue(NativeWorkspace.select(context,true))
        NativeWorkspace.initialize(context)
        val art=RestHomeArtwork(context)
        val store=RestHomeHouseholds.production(context,art.catalog)
        val device=UiDevice.getInstance(inst)
        fun await(label:String,description:Boolean=false,seconds:Long=90):UiObject2{
            val end=SystemClock.elapsedRealtime()+seconds*1000
            while(SystemClock.elapsedRealtime()<end){
                val found=device.findObject(if(description)By.desc(label)else By.text(label))
                if(found!=null&&found.visibleBounds.width()>0&&found.visibleBounds.height()>0)return found
                SystemClock.sleep(200)
            }
            error("control_missing: "+label)
        }
        fun stateOf(label:String,node:android.view.accessibility.AccessibilityNodeInfo?):String?{
            if(node==null)return null
            if(node.contentDescription?.toString()==label)return node.stateDescription?.toString()
            for(i in 0 until node.childCount)stateOf(label,node.getChild(i))?.let{return it}
            return null
        }
        fun state(label:String,expected:String){
            val end=SystemClock.elapsedRealtime()+90_000
            while(SystemClock.elapsedRealtime()<end){
                if(stateOf(label,inst.uiAutomation.rootInActiveWindow)?.contains(expected)==true)return
                SystemClock.sleep(200)
            }
            error("state_missing: "+label+" "+expected)
        }
        fun openHome(){
            val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            await("打开侧边栏",true).click()
            await("海岸日报").click()
            val listSelector=By.res("daily_home_list")
            val cardSelector=By.res("daily_rest_home_entry").clickable(true).enabled(true)
            val end=SystemClock.elapsedRealtime()+90_000
            var swipes=0
            while(SystemClock.elapsedRealtime()<end){
                val list=device.findObjects(listSelector).singleOrNull()
                if(list!=null&&list.visibleBounds.width()>0&&list.visibleBounds.height()>0){
                    val bounds=list.visibleBounds
                    val cards=device.findObjects(cardSelector).filter{card->
                        val r=card.visibleBounds
                        r.width()>0&&r.height()>0&&bounds.contains(r.centerX(),r.centerY())
                    }
                    if(cards.size==1){
                        cards.single().click()
                        await("返回海岸日报",true)
                        await("休憩箱状态",true)
                        return
                    }
                    if(list.isScrollable&&swipes<8){
                        device.swipe(bounds.centerX(),bounds.top+bounds.height()*4/5,bounds.centerX(),bounds.top+bounds.height()/3,20)
                        swipes++
                    }
                }
                SystemClock.sleep(300)
            }
            // Fixed structural diagnostics only; never dump a personal screen or text.
            error("rest_home_entry_missing home="+device.findObjects(listSelector).size+
                " tagged="+device.findObjects(By.res("daily_rest_home_entry")).size+
                " clickable="+device.findObjects(cardSelector).size+" swipes="+swipes)
        }

        // Only synthetic fixture data, created through the real canonical
        // stores. This test does NOT stand in for actual wardrobe clicks.
        val persistence=NativeWorkspace.persistence(context)
        val existing=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
        assertTrue("fresh independent synthetic emulator required",existing.conversations().isEmpty())
        assertNull(runBlocking{store.read()})
        assertNull(com.elementeracoast.app.core.local.LocalRestJournal(persistence).archive())
        val source=com.elementeracoast.app.core.local.MemoryLocalPersistence()
        val catalog=art.catalog
        val wardrobe=RestHomeHouseholds(catalog,source,null)
        val household=runBlocking{wardrobe.saveLocal(0,RestHomeContract.initial(catalog,
            art.namedAppearance("wolf","r54-model","Synthetic model"),
            art.namedAppearance("cat","r54-human","Synthetic human")).copy(humanEnabled=true))}
        val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(source,strictReads=true)
        val cid="r50-synthetic-source";val model="local:fixture/model"
        assertTrue(cache.conversations().none{it.id==cid})
        cache.putConversations(cache.conversations()+com.elementeracoast.app.core.remote.RemoteConversation(cid,"R50 Synthetic source"))
        val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
        val entry=com.elementeracoast.app.core.remote.RemoteTurn("r50-entry",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r50-user-entry","R50 exact original message"),com.elementeracoast.app.core.remote.RemoteVariant("r50-user-other","R50 alternate message"))))
        val base=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry))
        cache.putHistory(cid,base)
        val journal=com.elementeracoast.app.core.local.LocalRestJournal(source,art.loaded)
        assertNull(journal.archive())
        journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true,excerpt_enabled=true,excerpt_min=1))
        fun session(tid:String)=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(source,cid,tid,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
        val entered=session(entry.id).execute("r50-enter","rest_home_write_note","""{"kind":"enter","body":"R50 exact source note","reason":"fixture","emotion":"calm","energy":"low"}""")
        assertTrue(entered.output,entered.ok)
        val turn=com.elementeracoast.app.core.remote.RemoteTurn("r50-action",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r50-action-user","R50 fixture action"))))
        val history=base.copy(turns=listOf(entry.copy(user=entry.user.copy(active=1)),turn))
        cache.putHistory(cid,history)
        val action=session(turn.id).execute("r50-anchor","rest_home_anchor","""{"action":"use","room":"bedroom","layout_revision":0,"instance_id":"bedroom:bedroom-bed","anchor_id":"sleep-right"}""")
        assertTrue(action.output,action.ok)

        val evidence=journal.archive()!!.getValue("notes").let{(it as kotlinx.serialization.json.JsonArray).first() as kotlinx.serialization.json.JsonObject}.getValue("id").let{(it as kotlinx.serialization.json.JsonPrimitive).content}
        val grant=requireNotNull(journal.prepare(cid,turn.id,model,true,true))
        val portrait=com.elementeracoast.app.core.local.LocalPortraitStore(source)
        val candidate=portrait.submitSelf("R54 synthetic portrait","rewrite","fixture",cid,turn.id,model,1,"candidate",com.elementeracoast.app.core.local.LocalPortraitStore.grant(null),evidenceNoteIds=journal.validateEvidence(listOf(evidence),grant))
        assertEquals("pending",candidate.status)
        portrait.confirm("self_portrait",candidate.id,com.elementeracoast.app.core.remote.RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
        val dir=java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),"r54-device-archive").toFile()
        try{
            val app=context.packageName;val zip=File(dir,"fixture.zip")
            val manifest=com.elementeracoast.app.core.local.ArchiveV2Local.export(source,app,zip,restCatalog=catalog)
            val stage=com.elementeracoast.app.core.local.ArchiveV2Stage(dir,"stage")
            assertEquals(manifest,com.elementeracoast.app.core.local.ArchiveV2ZipReader.stage(zip,stage))
            val selection=setOf("chat","appearance","rest_journal","self_portrait")
            com.elementeracoast.app.core.local.ArchiveV2Local.restore(manifest,stage,selection,app,persistence,false,restCatalog=catalog)
            assertNull(runBlocking{store.read()});assertTrue(existing.conversations().isEmpty())
            com.elementeracoast.app.core.local.ArchiveV2Local.restore(manifest,stage,selection,app,persistence,true,restCatalog=catalog)
            assertEquals(household,runBlocking{store.read()})
        }finally{dir.deleteRecursively()}
        val restored=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
        assertEquals(kotlinx.serialization.json.JsonNull,restored.settings()["model_anchor"])
        val restoredRevision=(restored.settings().getValue("revision") as kotlinx.serialization.json.JsonPrimitive).content.toInt()
        restored.saveSettings(restoredRevision,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
        assertEquals(kotlinx.serialization.json.JsonNull,restored.settings()["model_anchor"])
        openHome()
        state("休憩箱画面 living","actors=2")
        await("书房").click();state("休憩箱画面 study","actors=2")
        await("卧室").click()
        state("休憩箱画面 bedroom","model=bedroom:bedroom-bed/sleep-left")
        state("休憩箱画面 bedroom","human=bedroom:bedroom-bed/sleep-right")
        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R54_NATIVE_FROZEN_ANCHOR_UI_OK")})
        await("返回海岸日报",true).click()
        await("返回",true).click()
        await("打开侧边栏",true).click()
        await("轨迹 / 记忆").click()
        await("自我画像").click()
        // The portrait uses a vertical scroll surface and a nested revision
        // disclosure. Navigate those exact controls, not a source shortcut.
        fun scrollText(selector:androidx.test.uiautomator.BySelector):UiObject2{
            repeat(10){
                device.findObject(selector)?.takeIf{it.visibleBounds.width()>0&&it.visibleBounds.height()>0}?.let{return it}
                val scroll=device.findObjects(By.scrollable(true)).maxByOrNull{it.visibleBounds.height()}?:error("control_missing: portrait scroll")
                if(!scroll.scroll(androidx.test.uiautomator.Direction.DOWN,.7f)){
                    device.findObject(selector)?.let{return it}
                    error("control_missing: portrait disclosure")
                }
            }
            error("control_missing: portrait disclosure bounded traversal")
        }
        scrollText(By.textStartsWith("修改记录 ·")).click()
        scrollText(By.textStartsWith("revision ")).click()
        scrollText(By.text("札记证据 1")).click()
        await("R50 exact source note")
        await("回到原消息").click()
        await("R50 exact original message")
        assertEquals(history.turns,requireNotNull(existing.history(cid)).turns)
        await("结束原文预览").click()
        await("R50 alternate message")
        assertEquals(history.turns,requireNotNull(existing.history(cid)).turns)
        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R54_NATIVE_EXCERPT_PREVIEW_UI_OK")})
    }

}
