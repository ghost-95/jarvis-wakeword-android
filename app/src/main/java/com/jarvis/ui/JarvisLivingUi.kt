package com.jarvis.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val BgBlack = Color(0xFF000000)
private val CardBg = Color(0xFF0B1219)
private val CardBorder = Color(0xFF1A2A3A)
private val CyanGlow = Color(0xFF00E5FF)
private val TextPrimary = Color(0xFFF0F6FC)
private val TextSecondary = Color(0xFF8B949E)

enum class JarvisTab(val label: String) {
    HOME("Home"),
    AGENTS("Agents"),
    TALK("Talk"),
    FINANCE("Finance"),
    SYSTEM("System")
}

data class AgentSpecialist(
    val id: String,
    val name: String,
    val role: String,
    val status: String,
    val accent: Color,
    val latency: String,
    val capabilities: List<String>,
    val activeTasks: List<String>,
    val metricLabel: String,
    val metricValue: String
)

val sevenAgents = listOf(
    AgentSpecialist("friday", "FRIDAY", "Voice & Comms", "SYNCED", Color(0xFFFF4D8D), "12ms",
        listOf("Natural Speech Synthesis & STT", "Multi-Channel Audio Telemetry", "Automated Routine Dispatch"),
        listOf("Audio Sync Verification — Done", "Ambient Noise Cancellation — Live"), "Audio Buffer", "16-bit 22kHz"),
    AgentSpecialist("xavier", "XAVIER", "Research & Search", "INDEXING", Color(0xFF7B61FF), "15ms",
        listOf("Multi-Source Knowledge Synthesis", "Real-Time Web Grounding", "Cross-Domain Reasoning"),
        listOf("Market Telemetry Research — Active", "Diagnostic Query — Complete"), "Graph Nodes", "4.8B"),
    AgentSpecialist("rocket", "ROCKET", "Coding & Dev", "DEPLOYING", Color(0xFFFF9800), "9ms",
        listOf("Python & Kotlin Script Synthesis", "CI/CD Pipeline Automation", "Local Inference Optimization"),
        listOf("Refactor Vision Pipeline — Done", "Memory Optimization — 78%"), "Build Status", "100%"),
    AgentSpecialist("fury", "FURY", "Security & Ops", "SECURE", Color(0xFFFF3B30), "8ms",
        listOf("Threat Detection & Prevention", "Encrypted Tunnel Monitoring", "System Integrity Audits"),
        listOf("Perimeter Telemetry — Secure", "Vulnerability Scan — 0 Threats"), "Risk Gate", "ON (100%)"),
    AgentSpecialist("karen", "KAREN", "Data & Assist", "ACTIVE", Color(0xFFFFD60A), "10ms",
        listOf("Personal Schedule Automation", "NLP & Routine Orchestration", "Memory Indexing"),
        listOf("Daily Briefing Synthesis — Done", "Decision Categorization — Ready"), "Managed Tasks", "14 Active"),
    AgentSpecialist("strange", "STRANGE", "Financial Intel", "ANALYZING", Color(0xFFA855F7), "14ms",
        listOf("Real-Time Portfolio Tracking", "Predictive Risk Modeling", "API Cost Anomaly Check"),
        listOf("Portfolio Evaluation — +4.2%", "Cross-Market Run — Done"), "Risk Level", "LOW"),
    AgentSpecialist("vision", "VISION", "Spatial & Memory", "STREAMING", Color(0xFF00E676), "11ms",
        listOf("3D Spatial Mesh Mapping", "Object Semantic Segmentation", "Environmental Telemetry"),
        listOf("Workspace Tracking — Live", "Telemetry Broadcast — Active"), "Depth Field", "3.2m")
)

data class ChatMessage(val isUser: Boolean, val text: String, val sender: String = "J.A.R.V.I.S.")

@Composable
fun JarvisAppRoot() {
    var selectedTab by remember { mutableStateOf(JarvisTab.HOME) }
    var selectedAgent by remember { mutableStateOf<AgentSpecialist?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = BgBlack,
        topBar = {
            JarvisTopBar(
                subtitle = when {
                    showSettings -> "SYSTEM SETTINGS • HYBRID NEURAL CORE"
                    selectedAgent != null -> "AGENT VIEW • ${selectedAgent!!.name} ACTIVE"
                    else -> "${selectedTab.label.uppercase()} • 7 SPECIALISTS SYNCED"
                },
                onSettingsClick = { showSettings = !showSettings }
            )
        },
        bottomBar = {
            if (!showSettings) {
                JarvisBottomBar(
                    selectedTab = selectedTab,
                    onTabSelected = {
                        selectedAgent = null
                        selectedTab = it
                    }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding).background(BgBlack)) {
            when {
                showSettings -> SettingsScreen(onBack = { showSettings = false })
                selectedAgent != null -> AgentDetailScreen(
                    agent = selectedAgent!!,
                    onBack = { selectedAgent = null }
                )
                selectedTab == JarvisTab.HOME -> HomeScreen(
                    onExploreAgents = { selectedTab = JarvisTab.AGENTS },
                    onSelectAgent = { selectedAgent = it }
                )
                selectedTab == JarvisTab.AGENTS -> AgentsNetworkScreen(
                    onAgentTap = { selectedAgent = it }
                )
                selectedTab == JarvisTab.TALK -> HandsFreeTalkScreen()
                selectedTab == JarvisTab.FINANCE -> FinanceScreen()
                selectedTab == JarvisTab.SYSTEM -> SystemScreen()
            }
        }
    }
}

@Composable
fun JarvisTopBar(subtitle: String, onSettingsClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("J.A.R.V.I.S.", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = 2.sp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(8.dp).clip(CircleShape).background(CyanGlow))
            }
            Text(subtitle, color = TextSecondary, fontSize = 10.sp, letterSpacing = 0.8.sp)
        }
        IconButton(onClick = onSettingsClick) {
            Icon(Icons.Default.Settings, contentDescription = "Settings", tint = CyanGlow)
        }
    }
}

@Composable
fun JarvisBottomBar(selectedTab: JarvisTab, onTabSelected: (JarvisTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF070C12))
            .border(BorderStroke(0.5.dp, CardBorder))
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        JarvisTab.entries.forEach { tab ->
            val active = tab == selectedTab
            val icon = when (tab) {
                JarvisTab.HOME -> Icons.Default.Home
                JarvisTab.AGENTS -> Icons.Default.Hub
                JarvisTab.TALK -> Icons.Default.GraphicEq
                JarvisTab.FINANCE -> Icons.Default.TrendingUp
                JarvisTab.SYSTEM -> Icons.Default.Memory
            }
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onTabSelected(tab) }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, contentDescription = tab.label, tint = if (active) CyanGlow else TextSecondary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(2.dp))
                Text(tab.label, color = if (active) CyanGlow else TextSecondary, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
fun SpinningCoreOrb(color: Color, size: Dp, strokeWidth: Dp = 3.dp) {
    val infiniteTransition = rememberInfiniteTransition(label = "orb")
    val angle by infiniteTransition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4500, easing = LinearEasing)),
        label = "angle"
    )
    Canvas(modifier = Modifier.size(size).rotate(angle)) {
        val r = this.size.minDimension / 2f
        drawCircle(
            brush = Brush.radialGradient(listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0.15f), Color.Transparent)),
            radius = r
        )
        drawCircle(color = color.copy(alpha = 0.7f), radius = r * 0.82f, style = Stroke(width = strokeWidth.toPx()))
        drawArc(
            color = Color.White.copy(alpha = 0.85f),
            startAngle = 0f, sweepAngle = 60f, useCenter = false,
            style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        )
        drawArc(
            color = color,
            startAngle = 180f, sweepAngle = 90f, useCenter = false,
            style = Stroke(width = strokeWidth.toPx() * 1.4f, cap = StrokeCap.Round)
        )
        drawCircle(color = Color.White.copy(alpha = 0.9f), radius = r * 0.22f)
    }
}

@Composable
fun HomeScreen(onExploreAgents: () -> Unit, onSelectAgent: (AgentSpecialist) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 20.dp)
    ) {
        item {
            HudCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("FRIDAY, JAN 1", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 1.sp)
                        Text("NEW DELHI • 17:42 IST", color = TextSecondary, fontSize = 11.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Cloud, contentDescription = "Weather", tint = CyanGlow, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("18°C • CLEAR", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("HUM 58% • AQI GOOD", color = Color(0xFF00E676), fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        item {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                SpinningCoreOrb(color = CyanGlow, size = 128.dp)
                Spacer(Modifier.height(10.dp))
                Text("Good evening, Hitesh.", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("All 7 specialist agents synchronized.", color = TextSecondary, fontSize = 12.sp)
            }
        }
        item {
            HudCard {
                Text("DAILY OVERVIEW & TASKS", color = CyanGlow, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(8.dp))
                Text("• Review Jarvis UI/UX commit in Termux", color = TextPrimary, fontSize = 13.sp)
                Text("• Check Strange market & CSV telemetry", color = TextPrimary, fontSize = 13.sp)
                Text("• Sync Vision spatial logs", color = TextSecondary, fontSize = 13.sp)
            }
        }
        item {
            HudCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("ACTIVE AGENTS NETWORK (7)", color = CyanGlow, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text("Explore →", color = CyanGlow, fontSize = 12.sp, modifier = Modifier.clickable { onExploreAgents() })
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    sevenAgents.forEach { agent ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { onSelectAgent(agent) }
                        ) {
                            SpinningCoreOrb(color = agent.accent, size = 34.dp, strokeWidth = 2.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(agent.name.take(3), color = TextSecondary, fontSize = 9.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AgentsNetworkScreen(onAgentTap: (AgentSpecialist) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Agents Network", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("7 autonomous spheres • Tap any agent to inspect", color = TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(360.dp), contentAlignment = Alignment.Center) {
            val radius = 128.dp
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SpinningCoreOrb(color = CyanGlow, size = 84.dp, strokeWidth = 3.dp)
                Spacer(Modifier.height(4.dp))
                Text("J.A.R.V.I.S.", color = CyanGlow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            sevenAgents.forEachIndexed { index, agent ->
                val angleRad = (2.0 * PI * index / sevenAgents.size) - (PI / 2.0)
                val xOffset = radius * cos(angleRad).toFloat()
                val yOffset = radius * sin(angleRad).toFloat()
                Column(
                    modifier = Modifier
                        .offset(x = xOffset, y = yOffset)
                        .clickable { onAgentTap(agent) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SpinningCoreOrb(color = agent.accent, size = 46.dp, strokeWidth = 2.dp)
                    Spacer(Modifier.height(3.dp))
                    Text(agent.name, color = TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        HudCard {
            Text(
                "ALL 7 AGENTS SYNCHRONIZED • Tap any sphere above to open its dedicated dashboard.",
                color = TextSecondary, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun HandsFreeTalkScreen() {
    val sampleTranscript = remember {
        listOf(
            ChatMessage(true, "Jarvis, check the status of all 7 agents and coordinate with Rocket."),
            ChatMessage(false, "All 7 specialists are synced. Rocket is compiling the UI branch and Fury reports 100% integrity."),
            ChatMessage(true, "What is Strange analyzing right now?"),
            ChatMessage(false, "Strange is tracking your portfolio telemetry and checking API cost pipelines.")
        )
    }
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().weight(0.46f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("ARC REACTOR CORE • HANDS-FREE ACTIVE", color = CyanGlow, fontSize = 10.sp, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(14.dp))
            SpinningCoreOrb(color = CyanGlow, size = 168.dp, strokeWidth = 4.dp)
            Spacer(Modifier.height(12.dp))
            Text("LISTENING & SPEAKING • VOSK LOCAL", color = Color(0xFF00E676), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Text("LIVE CONVERSATION TRANSCRIPT", color = TextSecondary, fontSize = 10.sp, letterSpacing = 1.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(0.54f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(sampleTranscript) { msg ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (msg.isUser) Color(0xFF132638) else CardBg)
                            .border(0.5.dp, if (msg.isUser) CyanGlow.copy(alpha = 0.5f) else CardBorder, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Column {
                            if (!msg.isUser) {
                                Text(msg.sender, color = CyanGlow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(2.dp))
                            }
                            Text(msg.text, color = TextPrimary, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AgentDetailScreen(agent: AgentSpecialist, onBack: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 20.dp)
    ) {
        item {
            Text("< BACK TO AGENTS NETWORK", color = CyanGlow, fontSize = 11.sp, modifier = Modifier.clickable { onBack() })
            Spacer(Modifier.height(10.dp))
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                SpinningCoreOrb(color = agent.accent, size = 100.dp, strokeWidth = 3.dp)
                Spacer(Modifier.height(8.dp))
                Text("${agent.name} • SPECIALIST", color = agent.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("${agent.role} • ${agent.status} (${agent.latency})", color = TextSecondary, fontSize = 12.sp)
            }
        }
        item {
            HudCard {
                Text("CORE CAPABILITIES", color = agent.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                agent.capabilities.forEach { Text("• $it", color = TextPrimary, fontSize = 13.sp) }
            }
        }
        item {
            HudCard {
                Text("ACTIVE TASK QUEUE", color = agent.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                agent.activeTasks.forEach { Text("▸ $it", color = TextPrimary, fontSize = 13.sp) }
            }
        }
        item {
            HudCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(agent.metricLabel, color = TextSecondary, fontSize = 13.sp)
                    Text(agent.metricValue, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun FinanceScreen() {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                SpinningCoreOrb(color = Color(0xFFA855F7), size = 96.dp)
                Spacer(Modifier.height(8.dp))
                Text("Financial Intelligence", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Managed by STRANGE • Predictive Telemetry", color = TextSecondary, fontSize = 12.sp)
            }
        }
        item {
            HudCard {
                Text("PORTFOLIO OVERVIEW", color = CyanGlow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Connected CSV Telemetry: Active", color = TextPrimary, fontSize = 14.sp)
                Text("Risk Level: LOW", color = Color(0xFF00E676), fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun SystemScreen() {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                SpinningCoreOrb(color = CyanGlow, size = 96.dp)
                Spacer(Modifier.height(8.dp))
                Text("Core System Diagnostic", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Vosk Local STT • Kokoro ONNX TTS Ready", color = TextSecondary, fontSize = 12.sp)
            }
        }
        item {
            HudCard {
                Text("HARDWARE & ENGINE TELEMETRY", color = CyanGlow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("• STT Engine: Vosk Local (Offline)", color = TextPrimary, fontSize = 13.sp)
                Text("• TTS Engine: Kokoro-82M ONNX", color = TextPrimary, fontSize = 13.sp)
                Text("• Wake Engine: Active ('JARVIS')", color = Color(0xFF00E676), fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("< BACK TO DASHBOARD", color = CyanGlow, fontSize = 12.sp, modifier = Modifier.clickable { onBack() })
            Spacer(Modifier.height(8.dp))
            Text("System Settings", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        item {
            HudCard {
                Text("AGENT MATRIX & VOICE", color = CyanGlow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("• Active Agents: 7 Specialists Synced", color = TextPrimary, fontSize = 13.sp)
                Text("• Hands-Free Trigger: Continuous Listening", color = TextPrimary, fontSize = 13.sp)
                Text("• Risk Defense Gate (FURY): Enabled", color = Color(0xFF00E676), fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun HudCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(0.75.dp, CardBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        content = content
    )
}
