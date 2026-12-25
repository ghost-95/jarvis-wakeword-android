package com.jarvis.wakeword

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object JarvisPalette {
    val Bg = Color(0xFF040A12)
    val Surface = Color(0xFF091421)
    val SurfaceAlt = Color(0xFF0D1B2B)
    val Cyan = Color(0xFF38D6FF)
    val CyanDim = Color(0x3338D6FF)
    val Amber = Color(0xFFF5A623)
    val Purple = Color(0xFFA855F7)
    val Green = Color(0xFF22C55E)
    val Red = Color(0xFFEF4444)
    val Text = Color(0xFFE6F4FF)
    val Muted = Color(0xFF8AA4B8)
}

enum class JarvisTab(val label: String, val badge: String? = null) {
    HOME("HOME"),
    VORTEX("VORTEX"),
    MISSION_HUB("MISSION HUB", "2 ACTIVE"),
    FINANCIAL_INTEL("FINANCIAL INTEL", "LIVE"),
    MEMORY("MEMORY", "8.4K"),
    KNOWLEDGE_GRAPH("KNOWLEDGE GRAPH"),
    VOICE_MODE("VOICE MODE", "LIVE"),
    CODE_LAB("CODE LAB"),
    SECURITY_GATE("SECURITY GATE"),
    SETTINGS("SETTINGS", "SYS_OK")
}

private const val VORTEX_AGSL = """
uniform float2 uRes;
uniform float uTime;
uniform float3 uAccent;

half4 main(float2 fragCoord) {
    float2 uv = (fragCoord - 0.5 * uRes) / min(uRes.x, uRes.y);
    float r = length(uv);
    float angle = atan(uv.y, uv.x);
    float swirl = sin(angle * 3.0 - r * 14.0 + uTime * 1.4) * 0.5 + 0.5;
    float core = exp(-r * 6.5);
    float halo = exp(-abs(r - 0.28) * 18.0) * 0.35;
    float3 col = uAccent * (core * 1.1 + halo * swirl);
    float alpha = clamp(core + halo * swirl, 0.0, 0.9);
    return half4(col * alpha, alpha);
}
"""

@Composable
fun JarvisHudShell(
    activeTab: JarvisTab,
    onSelectTab: (JarvisTab) -> Unit,
    promptText: String,
    onPromptChange: (String) -> Unit,
    onSendPrompt: () -> Unit,
    onMicClick: () -> Unit,
    content: @Composable (PaddingValues) -> Unit = {}
) {
    Scaffold(
        containerColor = JarvisPalette.Bg,
        topBar = {
            Column(
                modifier = Modifier
                    .background(JarvisPalette.Bg)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    HudIconButton(Icons.Outlined.Menu) {}
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "J.A.R.V.I.S.",
                            color = JarvisPalette.Text,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 3.sp
                        )
                        Text(
                            text = when (activeTab) {
                                JarvisTab.VORTEX -> "AUTONOMOUS MULTI-AGENT ORCHESTRATION"
                                JarvisTab.FINANCIAL_INTEL -> "SEC EDGAR & INSIDER NETWORK"
                                JarvisTab.MEMORY -> "PERSISTENT COGNITIVE MEMORY BANK"
                                JarvisTab.KNOWLEDGE_GRAPH -> "ENTITY RELATIONSHIPS & DISCLOSURES"
                                JarvisTab.MISSION_HUB -> "AUTONOMOUS EXECUTION HUB"
                                JarvisTab.CODE_LAB -> "AUTONOMOUS DEVELOPMENT LAB"
                                JarvisTab.SECURITY_GATE -> "RISK CLASSIFICATION & AUDIT"
                                JarvisTab.VOICE_MODE -> "REAL-TIME SPEECH HUB"
                                JarvisTab.SETTINGS -> "SYSTEM SETTINGS & DIAGNOSTICS"
                                JarvisTab.HOME -> "AUTONOMOUS ORCHESTRATION SYSTEM"
                            },
                            color = JarvisPalette.Muted,
                            fontSize = 9.sp,
                            letterSpacing = 1.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HudIconButton(Icons.Outlined.Tune) { onSelectTab(JarvisTab.SETTINGS) }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    JarvisTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) JarvisPalette.SurfaceAlt else JarvisPalette.Surface)
                                    .border(
                                        1.dp,
                                        if (selected) JarvisPalette.Cyan else JarvisPalette.CyanDim,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { onSelectTab(tab) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "[ ${tab.label} ]",
                                    color = if (selected) JarvisPalette.Text else JarvisPalette.Muted,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                            if (selected && tab.badge != null) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = tab.badge,
                                    color = JarvisPalette.Bg,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(JarvisPalette.Cyan)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(JarvisPalette.Bg)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HudIconButton(Icons.Outlined.Add) {}
                OutlinedTextField(
                    value = promptText,
                    onValueChange = onPromptChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = {
                        Text(
                            "Ask J.A.R.V.I.S... (or say \"Hey JARVIS\")",
                            color = JarvisPalette.Muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = JarvisPalette.Surface,
                        unfocusedContainerColor = JarvisPalette.Surface,
                        focusedBorderColor = JarvisPalette.Cyan,
                        unfocusedBorderColor = JarvisPalette.CyanDim,
                        focusedTextColor = JarvisPalette.Text,
                        unfocusedTextColor = JarvisPalette.Text
                    )
                )
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(JarvisPalette.Cyan.copy(alpha = 0.18f))
                        .border(1.5.dp, JarvisPalette.Cyan, CircleShape)
                        .clickable { onMicClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = "Voice", tint = JarvisPalette.Cyan)
                }
                HudIconButton(Icons.Outlined.Send, onClick = onSendPrompt)
            }
        }
    ) { innerPadding ->
        content(innerPadding)
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 10.dp)
        ) {
            item {
                when (activeTab) {
                    JarvisTab.HOME -> HomeTabContent(onSelectTab)
                    JarvisTab.VORTEX -> VortexTabContent(onSelectTab)
                    JarvisTab.MISSION_HUB -> MissionHubContent()
                    JarvisTab.FINANCIAL_INTEL -> FinancialIntelContent()
                    JarvisTab.MEMORY -> MemoryTabContent()
                    JarvisTab.KNOWLEDGE_GRAPH -> KnowledgeGraphContent()
                    JarvisTab.VOICE_MODE -> VoiceModeContent()
                    JarvisTab.CODE_LAB -> CodeLabContent()
                    JarvisTab.SECURITY_GATE -> SecurityGateContent()
                    JarvisTab.SETTINGS -> SettingsTabContent()
                }
            }
        }
    }
}

@Composable
private fun HudIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(JarvisPalette.Surface)
            .border(1.dp, JarvisPalette.CyanDim, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = JarvisPalette.Cyan, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun OrbitalCoreCanvas(
    nodes: List<Pair<String, Color>>,
    accent: Color = JarvisPalette.Cyan,
    timeSec: Float = 1.4f
) {
    val shaderModifier = remember(accent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = RuntimeShader(VORTEX_AGSL).apply {
                setFloatUniform("uAccent", accent.red, accent.green, accent.blue)
            }
            Modifier.graphicsLayer {
                shader.setFloatUniform("uRes", size.width, size.height)
                shader.setFloatUniform("uTime", timeSec)
                renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "compositingShader")
                    .asComposeRenderEffect()
            }
        } else {
            Modifier
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.16f), JarvisPalette.Bg)
                )
            )
            .border(1.dp, JarvisPalette.CyanDim, RoundedCornerShape(16.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().then(shaderModifier)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val orbitR = minOf(size.width, size.height) * 0.36f

            listOf(0.55f, 0.8f, 1.05f).forEach { mult ->
                drawCircle(
                    color = accent.copy(alpha = 0.22f),
                    radius = orbitR * mult,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.5f)
                )
            }

            nodes.forEachIndexed { idx, (_, color) ->
                val angle = (idx * (2.0 * PI / nodes.size) - PI / 2.0).toFloat()
                val nx = cx + cos(angle) * orbitR
                val ny = cy + sin(angle) * orbitR
                drawLine(
                    color = color.copy(alpha = 0.65f),
                    start = Offset(cx, cy),
                    end = Offset(nx, ny),
                    strokeWidth = 2f,
                    cap = StrokeCap.Round
                )
                drawCircle(color = color.copy(alpha = 0.22f), radius = 34f, center = Offset(nx, ny))
                drawCircle(color = color, radius = 28f, center = Offset(nx, ny), style = Stroke(2.5f))
            }

            drawCircle(color = accent.copy(alpha = 0.35f), radius = 56f, center = Offset(cx, cy))
            drawCircle(color = accent, radius = 44f, center = Offset(cx, cy), style = Stroke(3f))
        }

        nodes.forEachIndexed { idx, (label, color) ->
            val angle = (idx * (2.0 * PI / nodes.size) - PI / 2.0)
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val r = minOf(maxWidth, maxHeight) * 0.36f
                val dx = (cos(angle) * r.value).dp
                val dy = (sin(angle) * r.value).dp
                Text(
                    text = label,
                    color = color,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(x = dx, y = dy)
                )
            }
        }
    }
}

@Composable
private fun HudCard(
    title: String,
    subtitle: String,
    borderColor: Color = JarvisPalette.CyanDim,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = JarvisPalette.Surface,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = JarvisPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = JarvisPalette.Muted, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun HomeTabContent(onSelectTab: (JarvisTab) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OrbitalCoreCanvas(
            nodes = listOf(
                "RESEARCH" to JarvisPalette.Cyan,
                "PLANNING" to JarvisPalette.Cyan,
                "CODING" to JarvisPalette.Purple,
                "FINANCE" to JarvisPalette.Amber,
                "EXECUTION" to JarvisPalette.Green,
                "SECURITY" to JarvisPalette.Cyan
            )
        )
        HudCard(
            title = "Hello Sir, autonomous systems operational.",
            subtitle = "Awaiting directive or running background tasks."
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HudCard("02", "ACTIVE MISSIONS", modifier = Modifier.weight(1f))
            HudCard("0", "REMINDERS", modifier = Modifier.weight(1f))
            HudCard("₹14,250", "FINANCIAL INDEX", JarvisPalette.Amber, Modifier.weight(1f))
            HudCard("69%", "SYSTEM BATTERY", JarvisPalette.Green, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onSelectTab(JarvisTab.VORTEX) }, modifier = Modifier.weight(1f)) {
                Text("Vortex", fontSize = 11.sp, maxLines = 1)
            }
            OutlinedButton(onClick = { onSelectTab(JarvisTab.FINANCIAL_INTEL) }, modifier = Modifier.weight(1f)) {
                Text("Filings", fontSize = 11.sp, maxLines = 1)
            }
            OutlinedButton(onClick = { onSelectTab(JarvisTab.MEMORY) }, modifier = Modifier.weight(1f)) {
                Text("Memory", fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun VortexTabContent(onSelectTab: (JarvisTab) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HudCard(
            title = "SYS_STATUS: ACTIVE · RUNNING: 24/7 · SEC_LEVEL: LOW RISK",
            subtitle = "Orbital multi-agent orchestration active"
        )
        OrbitalCoreCanvas(
            nodes = listOf(
                "CORE" to JarvisPalette.Cyan,
                "PLANNING" to JarvisPalette.Cyan,
                "CODING" to JarvisPalette.Purple,
                "FINANCE" to JarvisPalette.Amber,
                "SECURITY" to JarvisPalette.Green,
                "RESEARCH" to JarvisPalette.Cyan
            )
        )
        HudCard(
            title = "APPROVAL QUEUE · 1 Pending",
            subtitle = "Review code draft • Autonomous check passed",
            borderColor = JarvisPalette.Amber
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSelectTab(JarvisTab.MISSION_HUB) }, modifier = Modifier.weight(1f)) {
                Text("Mission Hub", fontSize = 11.sp)
            }
            OutlinedButton(onClick = { onSelectTab(JarvisTab.SECURITY_GATE) }, modifier = Modifier.weight(1f)) {
                Text("Rules", fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun MissionHubContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HudCard("Mission ID #7108", "PLANNING [DONE] → RESEARCH [RUNNING] → VALIDATION [PENDING]")
        HudCard("Research Agent · Running", "Scanning sources & verifying profitability matrix.")
        HudCard("Coding Agent · Idling", "Scaffold ready for evaluation script.")
        HudCard(
            title = "APPROVAL REQUEST · MISSION #7108",
            subtitle = "Approve & Resume  |  Reject / Re-Plan",
            borderColor = JarvisPalette.Amber
        )
    }
}

@Composable
private fun FinancialIntelContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HudCard("NVDA | NVIDIA CORP", "NVDA +2.41% · AAPL +0.85% · TCS.NS +1.20%")
        OrbitalCoreCanvas(
            nodes = listOf(
                "10-Q" to JarvisPalette.Cyan,
                "BOARD" to JarvisPalette.Cyan,
                "SUBS" to JarvisPalette.Purple,
                "FORM 4" to JarvisPalette.Amber,
                "HOLDINGS" to JarvisPalette.Green
            ),
            accent = JarvisPalette.Amber
        )
        HudCard("SEC Filing Analyzer", "Latest 10-Q parsed • Cash reserves & R&D delta ready.")
        HudCard("Insider Transaction Intel", "Form 4 verified • Zero unusual buy spikes.")
    }
}

@Composable
private fun MemoryTabContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OrbitalCoreCanvas(
            nodes = listOf(
                "EPISODIC" to JarvisPalette.Cyan,
                "PREFS" to JarvisPalette.Purple,
                "RULES" to JarvisPalette.Amber,
                "GRAPH" to JarvisPalette.Green
            ),
            accent = JarvisPalette.Purple
        )
        HudCard("User Preferences & Habits", "Market briefs at 9 AM; code approvals required.")
        HudCard("Factual Knowledge Graph", "Linked entities, SEC filings, executive networks.")
    }
}

@Composable
private fun KnowledgeGraphContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OrbitalCoreCanvas(
            nodes = listOf(
                "FILINGS" to JarvisPalette.Cyan,
                "DIRECTORS" to JarvisPalette.Cyan,
                "SUPPLY" to JarvisPalette.Purple,
                "INSIDERS" to JarvisPalette.Amber,
                "PEERS" to JarvisPalette.Green
            )
        )
        HudCard("Selected Node", "Verified SEC EDGAR entity & executive overlap.")
    }
}

@Composable
private fun VoiceModeContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OrbitalCoreCanvas(nodes = listOf("MIC" to JarvisPalette.Cyan, "LOCK" to JarvisPalette.Green))
        HudCard("CORE · LISTENING", "Audio focus secured • Talk-over active.")
    }
}

@Composable
private fun CodeLabContent() {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = JarvisPalette.Surface,
        border = BorderStroke(1.dp, JarvisPalette.CyanDim)
    ) {
        Text(
            text = """
                object Autopilot {
                    private const val EVERY = 30 * 60 * 1000L
                    private const val MISSIONS_PER_DAY = 2
                }
            """.trimIndent(),
            color = JarvisPalette.Text,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            modifier = Modifier.padding(14.dp)
        )
    }
}

@Composable
private fun SecurityGateContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HudCard(
            title = "HIGH-RISK APPROVAL REQUIRED",
            subtitle = "LOW: Auto · MEDIUM: Confirm · HIGH: Explicit approval",
            borderColor = JarvisPalette.Red
        )
        HudCard("Access Tokens & Cryptography", "Keys in secure storage • 0 unauthorized calls.")
    }
}

@Composable
private fun SettingsTabContent() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HudCard("Model Routing", "Primary reasoning + fallback standby.")
        HudCard("Background Service", "Foreground mic + AudioFocus recovery active.")
    }
}
