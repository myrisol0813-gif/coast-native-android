package com.elementeracoast.app.core.local

import android.content.Context
import java.io.File

/** Remove only retired independent-notebook and pet data from the active installation.
 * Ordinary excerpts and all source chat and portrait text retain their original IDs and bytes. */
internal object RetiredCoastFeatures {
    private val keys=setOf("local.notebook.settings.v1","local.notebook.last.v1",
        "rest-home-owner","rest-furniture:living","rest-furniture:study","rest-furniture:bedroom")

    fun cleanStore(store:FileLocalPersistence){
        val volumes=store.retiredNotebookKeys()
        if(volumes.isEmpty()&&keys.none{store.get(it).isNotEmpty()}&&!LocalRestJournal(store).hasPetRecords())return
        store.atomicDelete { apply(it,volumes) }
    }

    internal fun apply(store:LocalPersistence,volumes:Set<String>){
        require(volumes.all{it.matches(Regex("local[.]notebook[.]volume[.]([1-9][0-9]*)"))})
        LocalRestJournal(store).retirePetRecords()
        (keys+volumes).forEach(store::remove)
    }

    fun cleanDeviceCopies(context:Context){
        context.deleteSharedPreferences("coast_desktop_pet_v1")
        context.deleteSharedPreferences("coast-notebook-ui")
        // Dedicated cache; never resolve through shared media or the original-art source.
        File(context.noBackupFilesDir,"rest-home-private-png-v1").takeIf{it.exists()}?.deleteRecursively()
    }
}
