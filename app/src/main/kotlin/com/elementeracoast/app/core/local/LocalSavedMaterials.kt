package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*
import java.time.Instant
import java.util.UUID

/** Runs inside the same local transaction as the original window deletion. */
internal fun retainSavedMaterials(store:LocalPersistence,source:RemoteConversation){
    val cid=source.id
    val side=LocalSideRecords(store);val rows=side.rows()
    fun JsonObject.value(k:String)=this[k]?.jsonPrimitive?.contentOrNull
    val treasures=rows.filter{it.kind=="vault_treasures"&&it.data.value("conversation_id")==cid}
    val stickers=LocalStickerLibrary(store)
    val originals=LocalAttachmentStore(store)
    val kept=treasures.filter{it.data.value("kind") in setOf("image","file")}.mapNotNull{it.data.value("source_id")}.toSet()+
        stickers.listOwner().filter{it.conversationId==cid}.map{it.attachmentId}+
        originals.entries().filter{it.metadata.value("conversation_id")==cid&&it.metadata.value("id")?.startsWith("att_dream_")==true&&it.metadata["turn_id"]==JsonNull}.mapNotNull{it.metadata.value("id")}
    val memory=LocalMemoryStore(store);val old=memory.snapshot()
    val scoped=old.entries.filter{it.value("conversation_id")==cid&&it["deleted_at"]==JsonNull}
    val independentVoice=rows.any{it.kind=="voice"&&it.data.value("conversation_id")==cid&&it.data.value("source")=="dream_tide"&&it.data["turn_id"]==JsonNull}
    val owner="saved-materials:"+UUID.randomUUID()
    if(treasures.isNotEmpty()||kept.isNotEmpty()||scoped.isNotEmpty()||independentVoice){
        val cache=RemoteCacheStore(store,strictReads=true);val now=Instant.now().toString()
        val c=RemoteConversation(owner,"独立珍藏（原聊天已删除）","main",now,now,source="saved_materials",sourceWindowId=cid,titleManual=true)
        cache.putConversations(cache.conversations()+c)
        cache.putHistory(owner,RemoteHistory(conversationId=owner,updatedAt=now))
        originals.moveSavedOriginals(cid,owner,kept)
        stickers.moveSavedOriginals(cid,owner)
    }
    side.removeConversation(cid,owner,kept)
    memory.write(old.copy(entries=old.entries.mapNotNull{if(it.value("conversation_id")!=cid)it else if(it in scoped)JsonObject(it+("conversation_id" to JsonPrimitive(owner)))else null},pockets=old.pockets.filterNot{it.value("conversation_id")==cid}))
    val calendar=LocalCalendarStore(store)
    calendar.restoreSnapshot(JsonArray(calendar.snapshot().map{v->val row=v.jsonObject;if(row.value("conversation_id")==cid)JsonObject(row-mapOf("conversation_id" to JsonNull,"source_turn_id" to JsonNull).keys)else row}))
}
