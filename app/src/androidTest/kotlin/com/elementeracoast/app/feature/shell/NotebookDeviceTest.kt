package com.elementeracoast.app.feature.shell

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.elementeracoast.app.core.local.*
import com.elementeracoast.app.core.remote.*
import com.elementeracoast.app.core.model.ConversationContextSettings
import com.elementeracoast.app.core.auth.MemoryAuthStore
import com.elementeracoast.app.core.network.CoastApiConfig
import com.elementeracoast.app.core.network.CoastHttpClient
import com.elementeracoast.app.feature.memory.MemoryRemoteDataSource
import com.elementeracoast.app.feature.memory.NotebookShortcut
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotebookDeviceTest {
    @Test fun realMemoryEntryAndOldCandidate(){
        val inst=InstrumentationRegistry.getInstrumentation();val ctx=inst.targetContext;val d=UiDevice.getInstance(inst)
        check(NativeWorkspace.select(ctx,true));NativeWorkspace.initialize(ctx)
        val s=NativeWorkspace.persistence(ctx);val cache=RemoteCacheStore(s);val cid="notebook-fixture"
        cache.putConversations(listOf(RemoteConversation(cid,"Synthetic notebook")))
        NotebookShortcut.set(ctx,true)
        val store=LocalNotebookStore(s)
        val grant=s.atomic{LocalNotebookStore(it).patch(buildJsonObject{put("expected_revision",1);put("mode","candidate");put("confirm_write",true);put("inject",true);put("fixed_n",1);put("random_enabled",false)})}
        for(i in 1..5){
            cache.putHistory(cid,RemoteHistory(conversationId=cid,contextSettings=ConversationContextSettings(localModelWriteEnabled=true),turns=listOf(RemoteTurn("t"+i,user=RemoteUserBranch(variants=listOf(RemoteVariant("u"+i,"synthetic input")))))))
            val p=s.atomic{LocalNotebookStore(it).append(cid,"t"+i,"u"+i,"fixture/model","call"+i,buildJsonObject{put("body","Synthetic paper "+i)},grant)}
            if(i in setOf(1,4))s.atomic{LocalNotebookStore(it).resolve(p.getValue("id").jsonPrimitive.content,"confirm")}
        }
        fun mark(v:String){inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint",v)})}
        val config=CoastApiConfig.production()
        assertSame(NativeWorkspace.transport,config.localTransport)
        val remote=MemoryRemoteDataSource(config,CoastHttpClient(config,MemoryAuthStore()).client)
        // Independent actual terminal HTTP interceptor probe on a DIFFERENT paper:
        // the UI-target candidates are never resolved by the test directly.
        val probe=store.archivePapers().first()
        val api=runBlocking{remote.resolveNotebook(probe.id,"confirm")}
        assertEquals("confirmed",api.status);assertEquals(api,store.archivePapers().first())
        assertEquals(api,runBlocking{remote.notebook()}.items.first())
        mark("NOTEBOOK_NATIVE_LOCAL_API_OK same workspace PATCH and GET #5")
        val prepared=LocalKnowledgeStore(s).context(listOf(RemoteChatMessage("user","fixture")),12000,"main_chat",cid,turnId="t5",modelId="fixture/model")
        val frozen=requireNotNull(prepared.receipt.notebook);assertEquals(listOf(api.id),frozen.items.map{it.id})
        assertTrue(prepared.messages.any{it.content.contains(api.body)})
        val original=cache.history(cid)!!
        val tail=original.turns.single()
        cache.putHistory(cid,original.copy(turns=listOf(tail.copy(assistant=RemoteAssistantBranches(
            activeByUserVariant=mapOf("0" to 0),variantsByUserVariant=mapOf("0" to listOf(RemoteVariant("notebook-reply","Synthetic saved reply",deskSlip=prepared.receipt,modelId="fixture/model"))))))))
        val before=store.archivePapers()
        assertEquals(listOf(5,4,3,2,1),before.map{it.seq})
        ctx.startActivity(requireNotNull(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        fun await(label:String,condition:()->Boolean){
            val end=SystemClock.elapsedRealtime()+25_000
            while(SystemClock.elapsedRealtime()<end){if(condition())return;SystemClock.sleep(120)}
            val uiError=d.hasObject(By.textContains("未确认"))||d.hasObject(By.textContains("请求未确认"))
            error("notebook condition missing: "+label+" uiError="+uiError+" status="+store.archivePapers().map{it.seq.toString()+":"+it.status})
        }
        fun root():AccessibilityNodeInfo?{
            if(android.os.Build.VERSION.SDK_INT>=34)inst.uiAutomation.clearCache()
            return inst.uiAutomation.rootInActiveWindow
        }
        fun find(predicate:(AccessibilityNodeInfo)->Boolean,node:AccessibilityNodeInfo?=root()):AccessibilityNodeInfo?{
            if(node==null)return null
            if(predicate(node))return node
            for(i in 0 until node.childCount)find(predicate,node.getChild(i))?.let{return it}
            return null
        }
        fun tag(value:String)=find({it.viewIdResourceName?.substringAfterLast('/')==value})
        fun control(label:String):UiObject2{
            await(label){(d.findObject(By.desc(label))?:d.findObject(By.text(label)))?.visibleBounds?.height()?.let{it>0}==true}
            return requireNotNull(d.findObject(By.desc(label))?:d.findObject(By.text(label)))
        }
        fun bounds(node:AccessibilityNodeInfo)=Rect().also(node::getBoundsInScreen)
        fun clickTag(value:String,listTag:String?=null){
            repeat(12){
                val node=tag(value)
                val area=listTag?.let{tag(it)}?.let(::bounds)?:Rect(0,0,d.displayWidth,d.displayHeight)
                if(node!=null&&node.isVisibleToUser&&node.isEnabled&&node.actionList.any{it.id==AccessibilityNodeInfo.ACTION_CLICK}){
                    val r=bounds(node)
                    if(r.height()>0&&r.width()>0&&area.contains(r)){
                        SystemClock.sleep(220)
                        val fresh=tag(value)
                        if(fresh!=null&&fresh.isVisibleToUser&&fresh.isEnabled&&bounds(fresh)==r){
                            assertTrue("actual accepted semantic click "+value,fresh.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                            mark("NOTEBOOK_NATIVE_UI_ACTION "+value+" accepted=true")
                            return
                        }
                    }
                }
                val list=listTag?.let{tag(it)}
                if(list!=null&&list.actionList.any{it.id==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD})list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(280)
            }
            error("no stable visible enabled action "+value)
        }
        fun openMemory(){
            control("打开侧边栏").click();control("轨迹 / 记忆").click();control("全局摘录").click()
            control("Synthetic paper 5")
        }
        openMemory()
        clickTag("notebook_confirm_3","notebook_list")
        await("confirm readback #3"){store.archivePapers().first{it.seq==3}.status=="confirmed"}
        control("已确认 #3")
        val after=store.archivePapers()
        assertEquals(before.map{it.id},after.map{it.id});assertEquals(before[2].copy(status="confirmed",resolvedAt=after[2].resolvedAt),after[2])
        assertEquals(after,runBlocking{remote.notebook()}.items)
        mark("NOTEBOOK_NATIVE_UI_CONFIRM_READBACK_OK original #3")
        clickTag("notebook_discard_2","notebook_list")
        control("丢弃候选？");clickTag("notebook_discard_cancel")
        assertEquals("pending",store.archivePapers().first{it.seq==2}.status)
        clickTag("notebook_discard_2","notebook_list")
        control("丢弃候选？");clickTag("notebook_discard_commit")
        await("discard readback #2"){store.archivePapers().first{it.seq==2}.status=="discarded"}
        control("已丢弃 #2")
        val visible=runBlocking{remote.notebook()}.items
        assertEquals(listOf(5,4,3,1),visible.map{it.seq});assertEquals(after.filter{it.seq!=2},visible)
        mark("NOTEBOOK_NATIVE_UI_DISCARD_READBACK_OK cancel and commit")
        control("返回").click()
        openMemory()
        assertEquals(visible,runBlocking{remote.notebook()}.items)
        control("设置").click();control("小本子设置")
        clickTag("notebook_shortcut_switch","notebook_settings_scroll")
        control("取消").click()
        assertTrue(NotebookShortcut.enabled(ctx))
        control("设置").click();control("小本子设置");clickTag("notebook_shortcut_switch","notebook_settings_scroll")
        control("保存").click()
        await("shortcut saved"){!NotebookShortcut.enabled(ctx)}
        control("返回").click()
        control("打开侧边栏").click();control("Synthetic notebook").click();control("Synthetic saved reply")
        assertFalse(d.hasObject(By.desc("小本子")))
        openMemory();control("设置").click();control("小本子设置");clickTag("notebook_shortcut_switch","notebook_settings_scroll");control("保存").click()
        await("shortcut enabled"){NotebookShortcut.enabled(ctx)}
        control("返回").click()
        control("Synthetic saved reply");control("小本子").click()
        clickTag("notebook_tab_snapshot")
        control("Synthetic paper 5")
        assertFalse(d.hasObject(By.text("Synthetic paper 3")))
        assertEquals(frozen,cache.history(cid)!!.turns.single().assistant.variantsByUserVariant.getValue("0").single().deskSlip!!.notebook)
        clickTag("notebook_tab_papers")
        control("Synthetic paper 5")
        control("关闭").click()
        mark("NOTEBOOK_NATIVE_UI_POPUP_SNAPSHOT_OK persisted group, shortcut cancel/save")
        mark("NOTEBOOK_NATIVE_REAL_MEMORY_ENTRY_OK")
    }
}
