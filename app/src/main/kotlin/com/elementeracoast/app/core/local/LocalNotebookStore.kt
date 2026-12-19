package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*

/** Historical notebook storage used only by archive export and restore. */
internal class LocalNotebookStore(private val store:LocalPersistence) {
    companion object {
        private const val LAST="local.notebook.last.v1"
        private const val VOLUME="local.notebook.volume.v1."
        const val BODY_BYTES=4000
        const val VOLUME_SIZE=100
        private val json=Json { encodeDefaults=true; ignoreUnknownKeys=false }
    }
    private fun last():Int=store.get(LAST,"0").toInt().also{require(it>=0)}
    private fun volume(seq:Int)=(seq-1)/VOLUME_SIZE+1
    private fun readVolume(v:Int):List<RemoteNotebookPaper> = json.parseToJsonElement(store.get(VOLUME+v,"[]")).jsonArray.map{json.decodeFromJsonElement(RemoteNotebookPaper.serializer(),it)}
    private fun putVolume(v:Int,papers:List<RemoteNotebookPaper>) {
        require(papers.size<=VOLUME_SIZE&&papers.all{it.volume==v&&volume(it.seq)==v})
        store.put(VOLUME+v,JsonArray(papers.map{json.encodeToJsonElement(RemoteNotebookPaper.serializer(),it)}).toString())
    }
    private fun descending():Sequence<RemoteNotebookPaper> = sequence {
        val end=last()
        if(end>0)for(v in volume(end) downTo 1)yieldAll(readVolume(v).asReversed())
    }
    fun archivePapers():List<RemoteNotebookPaper> = descending().toList()
    fun restorePapers(incoming:List<RemoteNotebookPaper>,write:Boolean):LocalRestoreCount {
        require(incoming.map{it.id}.distinct().size==incoming.size&&incoming.map{it.seq}.distinct().size==incoming.size)
        val existing=archivePapers()
        val byId=existing.associateBy{it.id}
        val bySeq=existing.associateBy{it.seq}
        val fresh=incoming.filter{it.id !in byId}
        for(p in incoming){
            require(p.id.matches(Regex("paper_[a-f0-9]{64}"))&&p.seq in 1..1000000&&p.volume==volume(p.seq)&&p.version==1)
            require(p.body.isNotBlank()&&p.body.encodeToByteArray().size<=BODY_BYTES&&p.model.length in 1..240&&p.windowTitle.length<=1000)
            require(listOf(p.conversationId,p.turnId,p.userVariantId).all{it.matches(Regex("[A-Za-z0-9_.:-]{1,240}"))}&&p.surface in setOf("main_chat","radio"))
            require(p.createdAt>=0&&p.status in setOf("pending","confirmed","discarded")&&if(p.status=="pending")p.resolvedAt==null else p.resolvedAt!=null&&p.resolvedAt>=p.createdAt)
            require(byId[p.id]?.let{it==p}!=false&&bySeq[p.seq]?.let{it.id==p.id}!=false){"摘录 ID 或原始序号冲突；保留目标原文，不重排。"}
        }
        if(write&&fresh.isNotEmpty()){
            for((v,items) in fresh.groupBy{it.volume})putVolume(v,(readVolume(v)+items).sortedBy{it.seq})
            store.put(LAST,maxOf(last(),fresh.maxOf{it.seq}).toString())
        }
        return LocalRestoreCount(fresh.size,incoming.size-fresh.size,0)
    }
}
