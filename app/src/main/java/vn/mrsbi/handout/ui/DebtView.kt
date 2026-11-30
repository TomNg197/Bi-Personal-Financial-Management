package vn.mrsbi.handout.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.mrsbi.handout.data.AppData
import vn.mrsbi.handout.data.Debt
import vn.mrsbi.handout.data.Rules
import vn.mrsbi.handout.data.Store
import vn.mrsbi.handout.data.billStudent
import vn.mrsbi.handout.data.restoreStudent
import vn.mrsbi.handout.data.settleStudent
import vn.mrsbi.handout.data.unbillStudent
import vn.mrsbi.handout.util.Format

private val DebtPink = Color(0xFFE85D8E)

/**
 * Fees of personal-class students counted by unpaid sessions, across months.
 * "Chốt & gửi tin" freezes the sessions up to today into a request with a ready message; "Đã thu" settles them.
 */
@Composable
fun DebtView(store: Store, data: AppData, snackbar: SnackbarHostState) {
    val debts = Rules.debts(data).sortedWith(compareBy(Format.byGivenName) { it.student.name })
    var message by remember { mutableStateOf<String?>(null) }   // student id
    var detail by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun settle(d: Debt) {
        val upto = d.bill?.upto ?: (d.present.maxOfOrNull { it.day } ?: return)
        val before = store.settleStudent(d.student.id, upto)
        Noel.celebrate()
        scope.launch {
            val job = launch {
                val r = snackbar.showSnackbar("Đã thu " + d.student.name, actionLabel = "Hoàn tác", duration = SnackbarDuration.Indefinite)
                if (r == SnackbarResult.ActionPerformed) store.restoreStudent(d.student.id, before)
            }
            delay(5000); snackbar.currentSnackbarData?.dismiss(); job.join()
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("total") { DebtTotal(debts) }
        if (debts.isEmpty()) item("none") {
            Text("Không bạn nào còn nợ học phí.", Modifier.padding(vertical = 24.dp, horizontal = 8.dp), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(debts, key = { it.student.id }) { d ->
            DebtRow(d, onOpen = { detail = d.student.id },
                onBill = { store.billStudent(d.student.id, d.present.maxOfOrNull { it.day } ?: Format.today()); message = d.student.id },
                onMessage = { message = d.student.id }, onPaid = { settle(d) }, onUnbill = { store.unbillStudent(d.student.id) })
        }
        item("end") { Spacer(Modifier.height(72.dp)) }
    }
    message?.let { id ->
        val bill = data.bills[id]
        val name = data.students.firstOrNull { it.id == id }?.name ?: ""
        if (bill == null) message = null
        else {
            val key = "debt|" + id + "|" + bill.closedAt
            DebtMessageDialog(Rules.debtMessage(data, id, bill.upto, store.bankInfo), name, data.sentNotices[key],
                onSent = { store.update { d -> d.copy(sentNotices = d.sentNotices + (key to System.currentTimeMillis())) } }, onClose = { message = null })
        }
    }
    detail?.let { id ->
        val d = debts.firstOrNull { it.student.id == id }
        val classes = data.classes.associateBy { it.id }
        if (d == null) detail = null
        else AlertDialog(onDismissRequest = { detail = null }, confirmButton = { TextButton(onClick = { detail = null }) { Text("Đóng") } },
            title = { Text(d.student.name + " · còn nợ") },
            text = {
                LazyColumn {
                    items((d.present + d.absent).sortedWith(compareBy({ it.day }, { it.startMinute }))) { r ->
                        val present = r in d.present
                        val after = d.bill != null && r.day > d.bill.upto
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(Format.shortDay(r.day) + " · " + (classes[r.classId]?.name ?: "") + if (after) " · sau khi chốt" else "", Modifier.weight(1f))
                            Text(if (present) Format.money(r.charges[d.student.id] ?: 0) else "Vắng", color = if (present) Color.Unspecified else Absent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            })
    }
}

@Composable
private fun DebtTotal(debts: List<Debt>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(Noel.hero(listOf(Color(0xFFE2568A), Color(0xFFF59AB8))))).padding(20.dp)) {
        Text("Còn nợ · tính theo buổi chưa thu", color = Color.White.copy(alpha = .95f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(Format.money(debts.sumOf { it.amount }), color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black)
        Text(debts.count { it.amount > 0 }.toString() + " bạn · " + debts.sumOf { it.count } + " buổi", color = Color.White.copy(alpha = .95f), fontSize = 15.sp)
    }
}

@Composable
private fun DebtRow(d: Debt, onOpen: () -> Unit, onBill: () -> Unit, onMessage: () -> Unit, onPaid: () -> Unit, onUnbill: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val inBill = d.bill?.let { b -> d.present.filter { it.day <= b.upto } } ?: emptyList()
    val newer = d.bill?.let { b -> d.present.count { it.day > b.upto } } ?: 0
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardBg).clickable { onOpen() }.padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(d.student.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(d.count.toString() + " buổi" + (d.present.firstOrNull()?.let { " · từ " + Format.shortDay(it.day) } ?: "") + if (d.absent.isNotEmpty()) " · vắng " + d.absent.size else "",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (d.bill != null) Text("Đã chốt " + inBill.size + " buổi ngày " + Format.shortDay(java.time.Instant.ofEpochMilli(d.bill.closedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()) +
                (if (newer > 0) " · +$newer buổi mới" else ""), fontSize = 14.sp, color = DebtPink, fontWeight = FontWeight.SemiBold)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Format.money(d.amount), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (d.bill != null) TextButton(onClick = onMessage, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.AutoMirrored.Filled.Send, null, tint = DebtPink, modifier = Modifier.size(16.dp)); Text(" Gửi tin", color = DebtPink, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(4.dp))
        if (d.bill == null) FilledTonalButton(onClick = onBill, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 12.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = Accent)) { Text("Chốt", fontWeight = FontWeight.Bold) }
        else FilledTonalButton(onClick = onPaid, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 12.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = Accent)) { Text("Đã thu", fontWeight = FontWeight.Bold) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Tuỳ chọn") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("Xem các buổi") }, onClick = { menu = false; onOpen() })
                if (d.bill == null) DropdownMenuItem(text = { Text("Đã thu (không cần gửi tin)") }, onClick = { menu = false; onPaid() })
                else {
                    DropdownMenuItem(text = { Text("Xem / gửi lại tin") }, onClick = { menu = false; onMessage() })
                    DropdownMenuItem(text = { Text("Bỏ chốt") }, onClick = { menu = false; onUnbill() })
                }
            }
        }
    }
}

@Composable
private fun DebtMessageDialog(text: String, name: String, sentAt: Long?, onSent: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onClose,
        title = { Text("Học phí · " + name) },
        text = {
            Column {
                SelectionContainer { Text(text, fontSize = 15.sp) }
                if (sentAt != null) Text("✓ Đã gửi " + java.text.SimpleDateFormat("dd/MM", java.util.Locale("vi")).format(java.util.Date(sentAt)),
                    Modifier.padding(top = 8.dp), fontSize = 14.sp, color = Earned, fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = { TextButton(onClick = {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Gửi học phí " + name))
            onSent(); onClose()
        }) { Text(if (sentAt == null) "Gửi" else "Gửi lại", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Để sau") } })
}
