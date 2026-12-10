package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*

/** Independent notebook. Call mutations inside the existing persistence transaction. */
internal class LocalNotebookStore(private val store:LocalPersistence) {
    companion object {
        const val GUIDE="这是你随身携带的近期记忆小册。它首先是写给你自己看的文字。可以留下最近的经历、观察、话题、心情、兴趣和未完成的思考，不必总结一切，也可以什么都不写。它不是自我画像、正式记忆库或汇报。区分自己的经历与其他模型留下的记录。"
        private const val SETTINGS="local.notebook.settings.v1"
        private const val LAST="local.notebook.last.v1"
        private const val VOLUME="local.notebook.volume.v1."
        const val BODY_BYTES=4000
        const val PER_TURN=3
        const val FIXED_MAX=10
        const val CONTEXT_COUNT=10
        const val CONTEXT_TOKENS=1200
        const val VOLUME_SIZE=100
        const val PAGE_SIZE=20
        private val json=Json { encodeDefaults=true; ignoreUnknownKeys=false }
        private fun conflict():Nothing=throw LocalToolFailure("notebook_conflict","摘录授权或来源已变化，请重新发起。")
        fun prompt(snapshot:RemoteDeskNotebook):String {
            if(snapshot.items.isEmpty())return ""
            return "【全局摘录 · 近期记忆小册】\n"+snapshot.settings.guide+"\n"+snapshot.items.joinToString("\n"){p->
                buildJsonObject{put("id",p.id);put("version",p.version);put("model",p.model);put("created_at",p.createdAt);put("window_title",p.windowTitle);put("surface",p.surface);put("body",p.body)}.toString()
            }
        }
        fun limits()=buildJsonObject {put("body_bytes",BODY_BYTES);put("per_turn",PER_TURN);put("fixed_max",FIXED_MAX);put("context_count",CONTEXT_COUNT);put("context_tokens",CONTEXT_TOKENS);put("volume_size",VOLUME_SIZE);put("page_size",PAGE_SIZE);put("guide_bytes",BODY_BYTES)}
    }
    fun settings():RemoteNotebookSettings=store.get(SETTINGS).takeIf{it.isNotEmpty()}?.let{json.decodeFromString(RemoteNotebookSettings.serializer(),it)}?:RemoteNotebookSettings(guide=GUIDE)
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
    fun patch(value:JsonObject):RemoteNotebookSettings {
        val old=settings()
        if(value["expected_revision"]?.jsonPrimitive?.intOrNull!=old.revision)conflict()
        require(value.keys.all{it in setOf("expected_revision","mode","inject","fixed_n","random_enabled","guide","confirm_write")})
        fun string(k:String,d:String)=value[k]?.jsonPrimitive?.let{require(it.isString);it.content}?:d
        fun bool(k:String,d:Boolean)=value[k]?.jsonPrimitive?.let{require(!it.isString);it.booleanOrNull?:error("invalid boolean")}?:d
        val mode=string("mode",old.mode)
        val n=value["fixed_n"]?.jsonPrimitive?.let{require(!it.isString);it.intOrNull?:error("invalid fixed_n")}?:old.fixedN
        val guide=string("guide",old.guide)
        require(mode in setOf("off","candidate","autonomous")&&n in 0..FIXED_MAX&&guide.encodeToByteArray().size<=BODY_BYTES)
        if(mode!=old.mode&&mode!="off"&&!bool("confirm_write",false))throw LocalToolFailure("notebook_confirmation_required","开启写入模式需要屋主明确确认。")
        val next=old.copy(mode=mode,inject=bool("inject",old.inject),fixedN=n,randomEnabled=bool("random_enabled",old.randomEnabled),guide=guide,revision=old.revision+1,writeEpoch=old.writeEpoch+if(mode!=old.mode)1 else 0)
        store.put(SETTINGS,json.encodeToString(RemoteNotebookSettings.serializer(),next));return next
    }
    fun page(before:Int?,limit:Int=PAGE_SIZE):JsonObject {
        require((before==null||before>0)&&limit in 1..PAGE_SIZE)
        val rows=descending().filter{it.status!="discarded"&&(before==null||it.seq<before)}.take(limit+1).toList()
        val items=rows.take(limit)
        return buildJsonObject{put("ok",true);put("settings",json.encodeToJsonElement(RemoteNotebookSettings.serializer(),settings()));put("limits",limits());put("items",JsonArray(items.map{json.encodeToJsonElement(RemoteNotebookPaper.serializer(),it)}));put("next_cursor",if(rows.size>limit)JsonPrimitive(items.last().seq)else JsonNull)}
    }
    fun resolve(id:String,action:String):JsonObject {
        require(action in setOf("confirm","discard"))
        val old=descending().firstOrNull{it.id==id}?:conflict()
        val status=if(action=="confirm")"confirmed"else "discarded"
        if(old.status!="pending"&&old.status!=status)conflict()
        val changed=old.status=="pending"
        val next=if(changed)old.copy(status=status,resolvedAt=System.currentTimeMillis())else old
        if(changed)putVolume(old.volume,readVolume(old.volume).map{if(it.id==id)next else it})
        return buildJsonObject{put("ok",true);put("changed",changed);put("paper",json.encodeToJsonElement(RemoteNotebookPaper.serializer(),next))}
    }
    fun append(cid:String,turn:String,userId:String,model:String,call:String,input:JsonObject,grant:RemoteNotebookSettings):JsonObject {
        val current=settings()
        if(grant.mode !in setOf("candidate","autonomous")||current.mode!=grant.mode||current.writeEpoch!=grant.writeEpoch)conflict()
        require(input.keys==setOf("body")&&model.isNotBlank()&&call.isNotBlank()&&call.length<=160)
        val body=input.getValue("body").jsonPrimitive.let{require(it.isString);it.content}
        require(body.isNotBlank()&&body.encodeToByteArray().size<=BODY_BYTES){"每张摘录最多4000 UTF-8字节，不截断。"}
        val cache=RemoteCacheStore(store,strictReads=true)
        val c=cache.conversations().firstOrNull{it.id==cid&&it.deletedAt==null&&it.roomType in setOf("main","radio")}?:conflict()
        val h=cache.history(cid)?:conflict()
        if(!h.contextSettings.localModelWriteEnabled)conflict()
        val t=h.turns.firstOrNull{it.id==turn}?:conflict()
        if(t.user.variants.getOrNull(t.user.active)?.let{it.id==userId&&!it.hidden}!=true)conflict()
        val key=JsonArray(listOf(cid,turn,userId,model,call).map(::JsonPrimitive)).toString()
        val id="paper_"+ArchiveV2Chunks.digest(key.encodeToByteArray())
        val prior=descending().filter{it.conversationId==cid&&it.turnId==turn&&it.userVariantId==userId}.toList()
        val old=prior.firstOrNull{it.id==id}
        if(old!=null){if(old.body!=body)conflict();return result(old,false)}
        if(prior.size>=PER_TURN)throw LocalToolFailure("notebook_turn_limit","每轮最多三张摘录。")
        val seq=last()+1;val now=System.currentTimeMillis();val confirmed=grant.mode=="autonomous"
        val paper=RemoteNotebookPaper(id,seq,volume(seq),body,if(confirmed)"confirmed"else "pending",1,now,if(confirmed)now else null,model,cid,c.title,if(c.roomType=="main")"main_chat"else "radio",turn,userId)
        putVolume(paper.volume,readVolume(paper.volume)+paper);store.put(LAST,seq.toString());return result(paper,true)
    }
    private fun result(p:RemoteNotebookPaper,created:Boolean)=buildJsonObject{put("ok",true);put("id",p.id);put("created",created);put("paper",json.encodeToJsonElement(RemoteNotebookPaper.serializer(),p))}
    fun select(budget:Int,draw:()->Double={kotlin.random.Random.nextDouble()}):RemoteDeskNotebook {
        val cfg=settings();val cap=budget.coerceIn(0,CONTEXT_TOKENS)
        var out=RemoteDeskNotebook(settings=cfg,budgetTokens=cap,reason=if(!cfg.inject)"injection_off"else if(cfg.fixedN==0&&!cfg.randomEnabled)"both_off"else "no_selection")
        if(!cfg.inject||cfg.fixedN==0&&!cfg.randomEnabled)return out
        val allowed=RemoteCacheStore(store,strictReads=true).conversations().filter{it.deletedAt==null}.map{it.id}.toSet()
        val papers=descending().filter{it.status=="confirmed"&&it.conversationId in allowed}
        val latest=papers.take(50).toList();val fixed=latest.take(cfg.fixedN)
        val random=mutableListOf<RemoteNotebookPaper>()
        if(cfg.randomEnabled){
            latest.forEachIndexed{i,p->if(p !in fixed&&draw()<when{ i<10->.3;i<20->.2;i<30->.1;else->.05 })random.add(p)}
            if(latest.size==50&&draw()<.01){val old=papers.drop(50).toList();if(old.isNotEmpty())random.add(old[(draw()*old.size).toInt().coerceIn(0,old.lastIndex)])}
        }
        for(p in fixed+random){
            val next=out.copy(items=(out.items+p).sortedBy{it.seq})
            val cost=LocalContextPolicy.estimate(prompt(next))
            out=if(next.items.size>CONTEXT_COUNT||cost>cap)out.copy(omittedBudget=out.omittedBudget+1)else next.copy(estimatedTokens=cost)
        }
        return out.copy(reason=if(out.items.isNotEmpty())"selected"else if(out.omittedBudget>0)"budget"else "no_selection",delivered=out.items.isNotEmpty())
    }
}
