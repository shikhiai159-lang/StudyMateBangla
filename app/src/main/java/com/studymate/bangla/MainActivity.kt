package com.studymate.bangla

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.room.*
import androidx.work.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

@Entity(tableName = "study_tasks")
data class StudyTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val subject: String,
    val details: String = "",
    val dueDate: String,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
@Entity(tableName = "study_notes")
data class StudyNote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val subject: String,
    val body: String,
    val updatedAt: Long = System.currentTimeMillis()
)
@Dao
interface StudyDao {
    @Query("SELECT * FROM study_tasks ORDER BY dueDate ASC, id DESC")
    fun tasks(): Flow<List<StudyTask>>
    @Insert suspend fun addTask(task: StudyTask)
    @Update suspend fun updateTask(task: StudyTask)
    @Delete suspend fun deleteTask(task: StudyTask)
    @Query("SELECT * FROM study_notes ORDER BY updatedAt DESC")
    fun notes(): Flow<List<StudyNote>>
    @Insert suspend fun addNote(note: StudyNote)
    @Update suspend fun updateNote(note: StudyNote)
    @Delete suspend fun deleteNote(note: StudyNote)
    @Query("SELECT * FROM study_tasks") suspend fun allTasks(): List<StudyTask>
    @Query("SELECT * FROM study_notes") suspend fun allNotes(): List<StudyNote>
    @Query("DELETE FROM study_tasks") suspend fun clearTasks()
    @Query("DELETE FROM study_notes") suspend fun clearNotes()
}
@Database(entities = [StudyTask::class, StudyNote::class], version = 1, exportSchema = false)
abstract class StudyDatabase : RoomDatabase() {
    abstract fun dao(): StudyDao
    companion object {
        @Volatile private var INSTANCE: StudyDatabase? = null
        fun get(context: Context) = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, StudyDatabase::class.java, "studymate.db").build().also { INSTANCE = it }
        }
    }
}

class ReminderWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val channel = "study_reminders"
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(channel, "Study reminders", NotificationManager.IMPORTANCE_DEFAULT))
        if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            val notification = NotificationCompat.Builder(applicationContext, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("StudyMate বাংলা")
                .setContentText("আজকের পড়ার লক্ষ্য ও অসম্পূর্ণ কাজগুলো দেখে নিন।")
                .setAutoCancel(true).build()
            nm.notify(1001, notification)
        }
        return Result.success()
    }
}
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StudyMateApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyMateApp() {
    val context = LocalContext.current
    val dao = remember { StudyDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    val tasks by dao.tasks().collectAsState(initial = emptyList())
    val notes by dao.notes().collectAsState(initial = emptyList())
    var page by remember { mutableStateOf("home") }
    var english by remember { mutableStateOf(false) }
    var dark by remember { mutableStateOf(false) }
    var goal by remember { mutableIntStateOf(120) }
    var studied by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var subjectFilter by remember { mutableStateOf("All") }
    var showTaskDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<StudyTask?>(null) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<StudyNote?>(null) }
    var timerTotal by remember { mutableIntStateOf(25 * 60) }
    var seconds by remember { mutableIntStateOf(25 * 60) }
    var running by remember { mutableStateOf(false) }
    var timerMode by remember { mutableIntStateOf(25) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val root = JSONObject()
            val ta = JSONArray()
            dao.allTasks().forEach { t -> ta.put(JSONObject().put("id",t.id).put("title",t.title).put("subject",t.subject).put("details",t.details).put("dueDate",t.dueDate).put("done",t.done).put("createdAt",t.createdAt)) }
            val na = JSONArray()
            dao.allNotes().forEach { n -> na.put(JSONObject().put("id",n.id).put("title",n.title).put("subject",n.subject).put("body",n.body).put("updatedAt",n.updatedAt)) }
            root.put("tasks",ta).put("notes",na)
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(root.toString(2)) }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Empty file")
                val root = JSONObject(raw)
                dao.clearTasks(); dao.clearNotes()
                val ta = root.getJSONArray("tasks")
                for (i in 0 until ta.length()) {
                    val o = ta.getJSONObject(i)
                    dao.addTask(StudyTask(title=o.getString("title"),subject=o.getString("subject"),details=o.optString("details"),dueDate=o.getString("dueDate"),done=o.optBoolean("done"),createdAt=o.optLong("createdAt",System.currentTimeMillis())))
                }
                val na = root.getJSONArray("notes")
                for (i in 0 until na.length()) {
                    val o = na.getJSONObject(i)
                    dao.addNote(StudyNote(title=o.getString("title"),subject=o.getString("subject"),body=o.getString("body"),updatedAt=o.optLong("updatedAt",System.currentTimeMillis())))
                }
            }
        }
    }

    LaunchedEffect(running) {
        while (running && seconds > 0) {
            kotlinx.coroutines.delay(1000)
            seconds--
        }
        if (seconds == 0) running = false
    }
    val labels = if (english) listOf("Dashboard","Tasks","Planner","Focus","Notes","Progress","Settings") else listOf("ড্যাশবোর্ড","কাজ","প্ল্যানার","ফোকাস","নোট","প্রগ্রেস","সেটিংস")
    val pages = listOf("home","tasks","planner","focus","notes","progress","settings")
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        Scaffold(
            topBar = { TopAppBar(title = { Text("StudyMate বাংলা", fontWeight = FontWeight.Bold) }, actions = {
                IconButton(onClick = { dark = !dark }) { Icon(if (dark) Icons.Default.LightMode else Icons.Default.DarkMode, null) }
            }) },
            bottomBar = {
                NavigationBar {
                    pages.forEachIndexed { i, p ->
                        NavigationBarItem(selected = page == p, onClick = { page = p }, icon = {
                            Icon(listOf(Icons.Default.Home,Icons.Default.CheckCircle,Icons.Default.CalendarMonth,Icons.Default.Timer,Icons.Default.Note,Icons.Default.Insights,Icons.Default.Settings)[i], null)
                        }, label = { Text(labels[i], maxLines = 1) })
                    }
                }
            }
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().padding(horizontal=16.dp)) {
                when(page) {
                    "home" -> {
                        Spacer(Modifier.height(12.dp))
                        Text(if (english) "Your learning, organized." else "আজকের পড়াশোনা, এক জায়গায়।", style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            StatCard(if(english)"Tasks done" else "সম্পন্ন কাজ", "${tasks.count{it.done}}/${tasks.size}", Modifier.weight(1f))
                            StatCard(if(english)"Notes" else "নোট", "${notes.size}", Modifier.weight(1f))
                            StatCard(if(english)"Daily goal" else "দৈনিক লক্ষ্য", "$studied/$goal min", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(16.dp))
                        Card(Modifier.fillMaxWidth(), shape=RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(16.dp)) {
                                Text(if(english)"Today's focus" else "আজকের লক্ষ্য", fontWeight=FontWeight.Bold)
                                LinearProgressIndicator(progress={ (studied.toFloat()/goal.coerceAtLeast(1)).coerceIn(0f,1f) }, Modifier.fillMaxWidth().padding(vertical=10.dp))
                                Text(if(english)"$studied of $goal minutes studied" else "$goal মিনিটের মধ্যে $studied মিনিট পড়া হয়েছে")
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    OutlinedButton(onClick={goal=(goal-15).coerceAtLeast(15)}) { Text("−") }
                                    Text("  $goal মিনিট  ")
                                    OutlinedButton(onClick={goal+=15}) { Text("+") }
                                    Spacer(Modifier.weight(1f))
                                    Button(onClick={page="focus"}) { Text(if(english)"Focus" else "ফোকাস শুরু") }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(if(english)"Upcoming tasks" else "আসন্ন পড়ার কাজ", style=MaterialTheme.typography.titleMedium, fontWeight=FontWeight.Bold)
                        val pending = tasks.filter{!it.done}.take(4)
                        if (pending.isEmpty()) Text(if(english)"No pending tasks. Add one from Tasks." else "কোনো অসম্পূর্ণ কাজ নেই। কাজ বিভাগ থেকে নতুন কাজ যোগ করুন।", Modifier.padding(12.dp))
                        pending.forEach { TaskRow(it, english, { scope.launch{dao.updateTask(it.copy(done=!it.done))} }, {editingTask=it;showTaskDialog=true}) }
                    }
                    "tasks","planner" -> {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(if(page=="tasks") (if(english)"Study tasks" else "পড়ার কাজ") else (if(english)"Study planner" else "স্টাডি প্ল্যানার"), style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Button(onClick={editingTask=null;showTaskDialog=true}) { Icon(Icons.Default.Add,null); Text(if(english)" Add" else " যোগ") }
                        }
                        if(page=="planner") Text(if(english)"Daily and weekly view · sorted by due date" else "দৈনিক ও সাপ্তাহিক পরিকল্পনা · তারিখ অনুযায়ী সাজানো", style=MaterialTheme.typography.bodySmall)
                        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(top=8.dp),label={Text(if(english)"Search tasks" else "কাজ খুঁজুন")},singleLine=true)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp), modifier=Modifier.padding(vertical=8.dp)) {
                            listOf("All","Math","English","বাংলা","Science","Other").forEach { s ->
                                FilterChip(selected=subjectFilter==s,onClick={subjectFilter=s},label={Text(if(s=="All") if(english)"All" else "সব" else s)})
                            }
                        }
                        LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            val filtered=tasks.filter{(subjectFilter=="All"||it.subject==subjectFilter) && (it.title.contains(query,true)||it.subject.contains(query,true))}
                            items(filtered,key={it.id}) { t -> TaskRow(t,english,{scope.launch{dao.updateTask(t.copy(done=!t.done))}},{editingTask=t;showTaskDialog=true}, {scope.launch{dao.deleteTask(t)}}) }
                        }
                    }
                    "focus" -> {
                        Spacer(Modifier.height(24.dp))
                        Text(if(english)"Focus session" else "মনোযোগ দিয়ে পড়ুন", style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(24.dp))
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected=timerMode==25,onClick={timerMode=25;timerTotal=1500;seconds=1500;running=false},label={Text("25 মিনিট")})
                            FilterChip(selected=timerMode==50,onClick={timerMode=50;timerTotal=3000;seconds=3000;running=false},label={Text("50 মিনিট")})
                        }
                        Spacer(Modifier.height(28.dp))
                        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                            Text("%02d:%02d".format(seconds/60,seconds%60),style=MaterialTheme.typography.displayLarge,fontWeight=FontWeight.Bold)
                        }
                        LinearProgressIndicator(progress={1f-seconds.toFloat()/timerTotal.coerceAtLeast(1)},Modifier.fillMaxWidth().padding(vertical=20.dp))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center) {
                            Button(onClick={running=!running},enabled=seconds>0) { Text(if(running) if(english)"Pause" else "বিরতি" else if(seconds==timerTotal) if(english)"Start" else "শুরু" else if(english)"Resume" else "চালু করুন") }
                            Spacer(Modifier.width(12.dp))
                            OutlinedButton(onClick={running=false;seconds=timerTotal}) { Text(if(english)"Reset" else "রিসেট") }
                        }
                        if(seconds==0) {
                            Text(if(english)"Session complete! Great work." else "সেশন সম্পন্ন! দারুণ কাজ করেছেন।",Modifier.align(Alignment.CenterHorizontally).padding(16.dp))
                            Button(onClick={studied+=timerMode;seconds=timerTotal}) { Text(if(english)"Add to daily study time" else "দৈনিক পড়ার সময়ে যোগ করুন") }
                        }
                    }
                    "notes" -> {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(if(english)"Digital notes" else "ডিজিটাল নোট",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Button(onClick={editingNote=null;showNoteDialog=true}) { Icon(Icons.Default.Add,null); Text(if(english)" Add" else " যোগ") }
                        }
                        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(vertical=8.dp),label={Text(if(english)"Search notes" else "নোট খুঁজুন")})
                        LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(notes.filter{it.title.contains(query,true)||it.body.contains(query,true)||it.subject.contains(query,true)},key={it.id}) { n ->
                                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment=Alignment.CenterVertically) { Text(n.title,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f)); Text(n.subject,style=MaterialTheme.typography.labelSmall) }
                                    Text(n.body,maxLines=3)
                                    Row { TextButton(onClick={editingNote=n;showNoteDialog=true}) { Text(if(english)"Edit" else "সম্পাদনা") }; TextButton(onClick={scope.launch{dao.deleteNote(n)}}) { Text(if(english)"Delete" else "মুছুন") } }
                                } }
                            }
                        }
                    }
                    "progress" -> {
                        Spacer(Modifier.height(12.dp))
                        Text(if(english)"Progress report" else "পড়াশোনার অগ্রগতি",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(16.dp))
                        StatCard(if(english)"Completed tasks" else "সম্পন্ন কাজ","${tasks.count{it.done}}",Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        StatCard(if(english)"Pending tasks" else "বাকি কাজ","${tasks.count{!it.done}}",Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        StatCard(if(english)"Completion rate" else "কাজ সম্পন্নের হার","${if(tasks.isEmpty()) 0 else tasks.count{it.done}*100/tasks.size}%",Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        StatCard(if(english)"Study time today" else "আজকের পড়ার সময়","$studied মিনিট",Modifier.fillMaxWidth())
                        Spacer(Modifier.height(12.dp))
                        Text(if(english)"Subject breakdown" else "বিষয় অনুযায়ী অগ্রগতি",fontWeight=FontWeight.Bold)
                        tasks.groupBy{it.subject}.forEach { (s,items) -> Text("$s  ·  ${items.count{it.done}}/${items.size}"); LinearProgressIndicator(progress={if(items.isEmpty())0f else items.count{it.done}.toFloat()/items.size},Modifier.fillMaxWidth().padding(bottom=8.dp)) }
                    }
                    "settings" -> {
                        Spacer(Modifier.height(12.dp))
                        Text(if(english)"Settings" else "সেটিংস",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        Row(verticalAlignment=Alignment.CenterVertically) { Text(if(english)"English language" else "English ভাষা",Modifier.weight(1f)); Switch(english,{english=it}) }
                        Row(verticalAlignment=Alignment.CenterVertically) { Text(if(english)"Dark mode" else "ডার্ক মোড",Modifier.weight(1f)); Switch(dark,{dark=it}) }
                        Divider()
                        Text(if(english)"Daily reminder" else "দৈনিক রিমাইন্ডার",fontWeight=FontWeight.Bold)
                        Button(onClick={
                            if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            val request=PeriodicWorkRequestBuilder<ReminderWorker>(24,TimeUnit.HOURS).build()
                            WorkManager.getInstance(context).enqueueUniquePeriodicWork("studymate_daily_reminder",ExistingPeriodicWorkPolicy.UPDATE,request)
                        },modifier=Modifier.fillMaxWidth()) { Text(if(english)"Enable daily reminder" else "দৈনিক নোটিফিকেশন চালু করুন") }
                        OutlinedButton(onClick={WorkManager.getInstance(context).cancelUniqueWork("studymate_daily_reminder")},modifier=Modifier.fillMaxWidth()) { Text(if(english)"Disable reminder" else "রিমাইন্ডার বন্ধ করুন") }
                        Divider()
                        Button(onClick={exportLauncher.launch("studymate-backup.json")},modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.Upload,null); Text(if(english)" Export backup" else " ব্যাকআপ Export") }
                        OutlinedButton(onClick={importLauncher.launch(arrayOf("application/json"))},modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.Download,null); Text(if(english)" Restore backup" else " ব্যাকআপ Restore") }
                        Text(if(english)"All study data is stored offline on this device. Export a backup before changing phones or reinstalling." else "আপনার পড়ার তথ্য এই ডিভাইসেই অফলাইনে সংরক্ষিত থাকে। ফোন বদলানো বা অ্যাপ পুনরায় ইনস্টল করার আগে ব্যাকআপ নিন।",style=MaterialTheme.typography.bodySmall,modifier=Modifier.padding(vertical=12.dp))
                    }
                }
            }
        }
    }
    if(showTaskDialog) TaskEditor(editingTask,english,{showTaskDialog=false},{ t -> scope.launch { if(editingTask==null) dao.addTask(t) else dao.updateTask(t.copy(id=editingTask!!.id)); showTaskDialog=false } })
    if(showNoteDialog) NoteEditor(editingNote,english,{showNoteDialog=false},{ n -> scope.launch { if(editingNote==null) dao.addNote(n) else dao.updateNote(n.copy(id=editingNote!!.id)); showNoteDialog=false } })
}

@Composable
fun StatCard(label:String,value:String,modifier:Modifier=Modifier) {
    Card(modifier,shape=RoundedCornerShape(16.dp)) { Column(Modifier.padding(12.dp)) { Text(label,style=MaterialTheme.typography.labelMedium); Text(value,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold) } }
}
@Composable
fun TaskRow(task:StudyTask,english:Boolean,onToggle:()->Unit,onEdit:()->Unit,onDelete:(()->Unit)?=null) {
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Checkbox(task.done,{onToggle()})
            Column(Modifier.weight(1f)) {
                Text(task.title,fontWeight=FontWeight.SemiBold)
                Text("${task.subject} · ${task.dueDate}",style=MaterialTheme.typography.bodySmall)
                if(task.details.isNotBlank()) Text(task.details,style=MaterialTheme.typography.bodySmall,maxLines=1)
            }
            IconButton(onClick=onEdit) { Icon(Icons.Default.Edit,null) }
            if(onDelete!=null) IconButton(onClick=onDelete) { Icon(Icons.Default.Delete,null) }
        }
    }
}
@Composable
fun TaskEditor(existing:StudyTask?,english:Boolean,onDismiss:()->Unit,onSave:(StudyTask)->Unit) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var subject by remember { mutableStateOf(existing?.subject ?: "বাংলা") }
    var details by remember { mutableStateOf(existing?.details ?: "") }
    var date by remember { mutableStateOf(existing?.dueDate ?: java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())) }
    AlertDialog(onDismissRequest=onDismiss,title={Text(if(english)"Study task" else "পড়ার কাজ")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title,{title=it},label={Text(if(english)"Title" else "কাজের নাম")},singleLine=true)
            OutlinedTextField(subject,{subject=it},label={Text(if(english)"Subject" else "বিষয়")},singleLine=true)
            OutlinedTextField(details,{details=it},label={Text(if(english)"Details" else "বিস্তারিত")})
            OutlinedTextField(date,{date=it},label={Text(if(english)"Due date (YYYY-MM-DD)" else "শেষ তারিখ (YYYY-MM-DD)")},singleLine=true)
        }
    },confirmButton={TextButton(onClick={if(title.isNotBlank()&&date.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) onSave(StudyTask(id=existing?.id?:0,title=title.trim(),subject=subject.trim().ifBlank{"Other"},details=details,dueDate=date,done=existing?.done?:false))}){Text(if(english)"Save" else "সংরক্ষণ")}},dismissButton={TextButton(onClick=onDismiss){Text(if(english)"Cancel" else "বাতিল")}})
}
@Composable
fun NoteEditor(existing:StudyNote?,english:Boolean,onDismiss:()->Unit,onSave:(StudyNote)->Unit) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var subject by remember { mutableStateOf(existing?.subject ?: "বাংলা") }
    var body by remember { mutableStateOf(existing?.body ?: "") }
    AlertDialog(onDismissRequest=onDismiss,title={Text(if(english)"Digital note" else "ডিজিটাল নোট")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title,{title=it},label={Text(if(english)"Title" else "শিরোনাম")})
            OutlinedTextField(subject,{subject=it},label={Text(if(english)"Subject" else "বিষয়")})
            OutlinedTextField(body,{body=it},label={Text(if(english)"Write your note" else "নোট লিখুন")},minLines=4)
        }
    },confirmButton={TextButton(onClick={if(title.isNotBlank()&&body.isNotBlank()) onSave(StudyNote(id=existing?.id?:0,title=title.trim(),subject=subject.trim().ifBlank{"Other"},body=body))}){Text(if(english)"Save" else "সংরক্ষণ")}},dismissButton={TextButton(onClick=onDismiss){Text(if(english)"Cancel" else "বাতিল")}})
}
