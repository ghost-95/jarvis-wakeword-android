package com.jarvis.wakeword.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private object JColors {
    val BgDeep = Color(0xFF060E18)
    val BgTop = Color(0xFF0B192B)
    val Card = Color(0xFF0E1D2F).copy(alpha = 0.78f)
    val Border = Color(0xFF38BDF8).copy(alpha = 0.22f)
    val Nav = Color(0xFF07111D).copy(alpha = 0.94f)
    val Cyan = Color(0xFF38BDF8)
    val Glow = Color(0xFF00E5FF)
    val Emerald = Color(0xFF10B981)
    val Pink = Color(0xFFF472B6)
    val Blue = Color(0xFF60A5FA)
    val Amber = Color(0xFFF59E0B)
    val Red = Color(0xFFEF4444)
    val Purple = Color(0xFFA78BFA)
    val Yellow = Color(0xFFFACC15)
    val Text = Color(0xFFF1F5F9)
    val Muted = Color(0xFF94A3B8)
    val Grad = Brush.verticalGradient(listOf(BgTop, BgDeep, Color(0xFF040A12)))
}

enum class JarvisTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Public),
    AGENTS("Agents", Icons.Rounded.Hub),
    TALK("Talk", Icons.Rounded.GraphicEq),
    FINANCE("Finance", Icons.Rounded.ShowChart),
    SYSTEM("System", Icons.Rounded.Speed)
}

@Composable
fun JarvisLivingScreen(onSpeakRequested: (agent: String, text: String) -> Unit = { _, _ -> }) {
    var tab by remember { mutableStateOf(JarvisTab.HOME) }
    var agent by remember { mutableStateOf("JARVIS") }
    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(JColors.Nav).border(0.5.dp, JColors.Border).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                JarvisTab.entries.forEach { t ->
                    val sel = t == tab
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { tab = t }.padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Box(Modifier.width(28.dp).height(2.dp).background(if (sel) JColors.Glow else Color.Transparent))
                        Spacer(Modifier.height(4.dp))
                        Icon(t.icon, t.label, tint = if (sel) JColors.Glow else JColors.Muted, modifier = Modifier.size(22.dp))
                        Text(t.label, color = if (sel) JColors.Glow else JColors.Muted, fontSize = 10.sp)
                    }
                }
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().background(JColors.Grad).padding(pad)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("J.A.R.V.I.S.", color = JColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(8.dp).clip(CircleShape).background(JColors.Glow))
                    }
                    Text(
                        when (tab) {
                            JarvisTab.HOME -> "SYSTEM ONLINE • HYBRID NEURAL CORE v2.4"
                            JarvisTab.AGENTS -> "SYSTEM ONLINE • 7 SPECIALISTS ACTIVE"
                            JarvisTab.TALK -> "TALK • FRIDAY ACTIVE • VOICE STREAMING"
                            JarvisTab.FINANCE -> "FINANCE • STRANGE AGENT ACTIVE"
                            JarvisTab.SYSTEM -> "SYSTEM • DIAGNOSTICS & TELEMETRY"
                        },
                        color = JColors.Muted, fontSize = 10.sp
                    )
                }
                Text(
                    "VOSK LOCAL • 14ms", color = JColors.Cyan, fontSize = 10.sp,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(JColors.Card).border(1.dp, JColors.Border, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            when (tab) {
                JarvisTab.HOME -> HomeTab { tab = JarvisTab.AGENTS }
                JarvisTab.AGENTS -> AgentsTab(agent) { agent = it }
                JarvisTab.TALK -> TalkTab(agent) { onSpeakRequested(agent, it) }
                JarvisTab.FINANCE -> FinanceTab()
                JarvisTab.SYSTEM -> SystemTab()
            }
        }
    }
}

@Composable
@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(JColors.Card).border(1.dp, JColors.Border, RoundedCornerShape(16.dp)).padding(14.dp),
        content = content
    )
}

@Composable
private fun NeuralOrb(primary: Color = JColors.Glow, secondary: Color = JColors.Purple, size: Dp = 190.dp) {
    val angle by rememberInfiniteTransition(label = "orb").animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "a")
    Canvas(Modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension / 2.4f
        drawCircle(Brush.radialGradient(listOf(primary.copy(alpha = 0.45f), Color.Transparent), c, r * 1.35f), r * 1.35f, c)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), primary.copy(alpha = 0.55f), secondary.copy(alpha = 0.25f)), c, r * 0.48f), r * 0.48f, c)
        listOf(0f, 55f, 120f).forEachIndexed { i, tilt ->
            rotate(angle + tilt, c) {
                drawOval(if (i % 2 == 0) primary.copy(alpha = 0.65f) else secondary.copy(alpha = 0.65f), Offset(c.x - r, c.y - r * 0.42f), Size(r * 2f, r * 0.84f), style = Stroke(2.2f, cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
private fun HomeTab(onExplore: () -> Unit) = LazyColumn(Modifier.fillMaxSize(), PaddingValues(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
    item { NeuralOrb(size = 195.dp) }
    item { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("Good evening, Neeraj.", color = JColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold); Text("Ready when you are. System fully synchronized.", color = JColors.Muted, fontSize = 13.sp) } }
    item { GlassCard { Text("4 decisions • 14 min", color = JColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp); Text("Your calendar is clear for the rest of the day.", color = JColors.Muted, fontSize = 12.sp) } }
    item {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            GlassCard(Modifier.weight(1f)) { Text("Today — 2 of 3 done", color = JColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold); Text("✓ Choose a thumbnail", color = JColors.Muted, fontSize = 11.sp); Text("• Review the first cut", color = JColors.Glow, fontSize = 11.sp) }
            GlassCard(Modifier.weight(1f)) {
                Text("Agents Network — 7 active", color = JColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    listOf("F" to JColors.Pink, "X" to JColors.Blue, "R" to JColors.Amber, "U" to JColors.Red).forEach { (k, c) ->
                        Box(Modifier.size(28.dp).clip(CircleShape).background(c.copy(alpha = 0.25f)).border(1.dp, c, CircleShape), Alignment.Center) { Text(k, color = c, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Explore 7 Specialists →", color = JColors.Cyan, fontSize = 11.sp, modifier = Modifier.clickable { onExplore() })
            }
        }
    }
}

@Composable
private fun AgentsTab(selected: String, onSelect: (String) -> Unit) {
    val agents = listOf("FRIDAY" to JColors.Pink, "XAVIER" to JColors.Blue, "ROCKET" to JColors.Amber, "VISION" to JColors.Emerald, "STRANGE" to JColors.Purple, "KAREN" to JColors.Yellow)
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Agents Network", color = JColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.size(320.dp), Alignment.Center) {
            NeuralOrb(size = 150.dp)
            agents.forEachIndexed { i, (name, col) ->
                val rad = Math.toRadians((i * 60.0) - 90.0)
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.offset((cos(rad) * 118).dp, (sin(rad) * 118).dp).clickable { onSelect(name) }) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(col.copy(alpha = if (selected == name) 0.45f else 0.22f)).border(2.dp, col, CircleShape), Alignment.Center) { Text(name.take(1), color = Color.White, fontWeight = FontWeight.Bold) }
                    Text(name, color = JColors.Text, fontSize = 10.sp)
                }
            }
        }
        GlassCard { Text("Active Core: $selected", color = JColors.Glow, fontWeight = FontWeight.Bold); Text("Synced with Kokoro-82M & Vosk local pipeline.", color = JColors.Muted, fontSize = 12.sp) }
    }
}

@Composable
private fun TalkTab(agent: String, onSend: (String) -> Unit) = Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    NeuralOrb(JColors.Pink, JColors.Glow, 180.dp)
    Text("LISTENING • SPEAK NOW", color = JColors.Glow, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(14.dp))
    GlassCard { Text("J.A.R.V.I.S. ($agent Specialist)", color = JColors.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold); Text("Offline Vosk STT & Kokoro-82M TTS standing by.", color = JColors.Text, fontSize = 13.sp) }
    Spacer(Modifier.weight(1f))
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        OutlinedButton({ onSend("Session ended.") }) { Text("End Session", color = JColors.Red, fontSize = 12.sp) }
        Box(Modifier.size(62.dp).clip(CircleShape).background(JColors.Glow.copy(alpha = 0.2f)).border(2.dp, JColors.Glow, CircleShape).clickable { onSend("All systems nominal.") }, Alignment.Center) {
            Icon(Icons.Rounded.Mic, "Speak", tint = JColors.Glow, modifier = Modifier.size(28.dp))
        }
        OutlinedButton({ onSend("Interrupted.") }) { Text("Interrupt", color = JColors.Amber, fontSize = 12.sp) }
    }
}

@Composable
private fun FinanceTab() {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Box(contentAlignment = Alignment.Center) {
                NeuralOrb(JColors.Emerald, JColors.Amber, 180.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("PORTFOLIO", color = JColors.Muted, fontSize = 10.sp)
                    Text("$124,850", color = JColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("+4.2% TODAY", color = JColors.Emerald, fontSize = 11.sp)
                }
            }
        }
        item {
            GlassCard {
                Text("Market Trend & Predictive Telemetry", color = JColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Canvas(Modifier.fillMaxWidth().height(72.dp).padding(top = 8.dp)) {
                    val pts = listOf(0.8f, 0.65f, 0.72f, 0.48f, 0.55f, 0.30f, 0.18f)
                    val path = Path().apply {
                        pts.forEachIndexed { i, v ->
                            val x = i * (size.width / (pts.size - 1))
                            val y = v * size.height
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                    }
                    drawPath(path, JColors.Emerald, style = Stroke(4f, cap = StrokeCap.Round))
                }
            }
        }
    }
}

@Composable
private fun SystemTab() {
    var rate by remember { mutableStateOf(1.0f) }
    var sens by remember { mutableStateOf(0.65f) }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NeuralOrb(JColors.Cyan, JColors.Emerald, 160.dp)
        GlassCard {
            Text("STT: Vosk Local • TTS: Kokoro-82M (sid=26)", color = JColors.Cyan, fontSize = 12.sp)
            Slider(value = rate, onValueChange = { rate = it }, valueRange = 0.7f..1.4f)
        }
        GlassCard {
            Text("Wake Sensitivity: %.2f".format(sens), color = JColors.Text, fontSize = 12.sp)
            Slider(value = sens, onValueChange = { sens = it }, valueRange = 0.2f..0.95f)
        }
    }
}
