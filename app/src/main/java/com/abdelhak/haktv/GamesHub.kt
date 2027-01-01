package com.abdelhak.haktv

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.random.Random

private val GbBg = Color(0xFF0A0E14)
private val GbCard = Color(0xFF131922)
private val GbEmerald = Color(0xFF10D98D)
private val GbSky = Color(0xFF38BDF8)
private val GbCrimson = Color(0xFFEF4444)
private val GbGold = Color(0xFFD4AF37)
private val GbViolet = Color(0xFFA78BFA)
private val GbText = Color(0xFFF3F4F6)
private val GbAsh = Color(0xFF9CA3AF)

private fun getGbBest(ctx: Context, key: String): Int =
    ctx.getSharedPreferences("haktv_games_v1082", Context.MODE_PRIVATE).getInt(key, 0)

private fun saveGbBest(ctx: Context, key: String, score: Int): Int {
    val sp = ctx.getSharedPreferences("haktv_games_v1082", Context.MODE_PRIVATE)
    val prev = sp.getInt(key, 0)
    return if (score > prev) {
        sp.edit().putInt(key, score).apply()
        score
    } else prev
}

@Composable
fun GamesHubSection(accentPrimary: Color) {
    var activeGame by remember { mutableStateOf("brick") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("🎮 صالة الألعاب الجديدة PRO", color = accentPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Text("4 ألعاب · بدون نت", color = GbEmerald, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }

        // Clean 2x2 selector grid for the 4 brand-new games
        val games = listOf(
            Triple("brick", "🧱 كاسر الطوب", GbSky),
            Triple("snake", "🐍 ثعبان النيون", GbEmerald),
            Triple("space", "🚀 تحدي الفضاء", GbViolet),
            Triple("trivia", "🧠 مسابقة الجزائر", GbGold)
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            games.chunked(2).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowItems.forEach { (id, label, col) ->
                        val sel = activeGame == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) col else GbCard)
                                .border(1.dp, if (sel) col else col.copy(0.32f), RoundedCornerShape(12.dp))
                                .clickable { activeGame = id }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                color = if (sel) Color(0xFF06090D) else GbText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        when (activeGame) {
            "brick" -> BrickBreakerGame()
            "snake" -> NeonSnakeGame()
            "space" -> SpaceJetGame()
            else -> TriviaBlitzGame()
        }
    }
}

// ───────────────────────────────────────────────────────────────
// 1) BRICK BREAKER (كاسر الطوب الاحترافي)
// ───────────────────────────────────────────────────────────────
private data class BrickItem(val row: Int, val col: Int, val alive: Boolean, val bonus: Boolean)

@Composable
private fun BrickBreakerGame() {
    val ctx = LocalContext.current
    val rows = 4
    val cols = 6

    fun buildBricks(): List<BrickItem> = (0 until rows).flatMap { r ->
        (0 until cols).map { c -> BrickItem(r, c, alive = true, bonus = (r == 0 && c % 2 == 0)) }
    }

    var playing by remember { mutableStateOf(false) }
    var score by remember { mutableStateOf(0) }
    var best by remember { mutableStateOf(getGbBest(ctx, "best_brick")) }
    var level by remember { mutableStateOf(1) }
    var lives by remember { mutableStateOf(3) }
    var paddleX by remember { mutableStateOf(0.5f) } // 0..1 normalized
    var ballX by remember { mutableStateOf(0.5f) }
    var ballY by remember { mutableStateOf(0.76f) }
    var vx by remember { mutableStateOf(0.011f) }
    var vy by remember { mutableStateOf(-0.015f) }
    var bricks by remember { mutableStateOf(buildBricks()) }
    var status by remember { mutableStateOf("اضغط «ابدأ» وحرّك المضرب بلمسة إصبعك") }

    fun resetGame() {
        score = 0
        level = 1
        lives = 3
        paddleX = 0.5f
        ballX = 0.5f
        ballY = 0.76f
        vx = 0.011f
        vy = -0.015f
        bricks = buildBricks()
        status = "مستوى 1 · اكسر كل القوالب!"
        playing = true
    }

    LaunchedEffect(playing, level) {
        while (playing) {
            delay(22L)
            var nx = ballX + vx
            var ny = ballY + vy
            if (nx < 0.03f || nx > 0.97f) {
                vx = -vx
                nx = nx.coerceIn(0.03f, 0.97f)
            }
            if (ny < 0.03f) {
                vy = abs(vy)
                ny = 0.03f
            }
            // Paddle bounce
            if (ny in 0.85f..0.90f && vy > 0 && abs(nx - paddleX) < 0.14f) {
                val delta = (nx - paddleX) / 0.14f
                vx = (delta * 0.018f).coerceIn(-0.02f, 0.02f)
                vy = -abs(vy)
                ny = 0.85f
            }
            // Brick collision
            var hitIdx = -1
            for (i in bricks.indices) {
                val b = bricks[i]
                if (!b.alive) continue
                val bx0 = b.col / cols.toFloat() + 0.01f
                val bx1 = (b.col + 1) / cols.toFloat() - 0.01f
                val by0 = 0.08f + b.row * 0.08f
                val by1 = by0 + 0.065f
                if (nx in bx0..bx1 && ny in by0..by1) {
                    hitIdx = i
                    break
                }
            }
            if (hitIdx >= 0) {
                val hit = bricks[hitIdx]
                bricks = bricks.toMutableList().apply { this[hitIdx] = hit.copy(alive = false) }
                vy = -vy
                score += if (hit.bonus) 25 else 10
                best = saveGbBest(ctx, "best_brick", score)
                if (bricks.none { it.alive }) {
                    level += 1
                    bricks = buildBricks()
                    ballX = 0.5f; ballY = 0.76f
                    vx *= 1.08f; vy = -abs(vy * 1.08f).coerceAtMost(0.024f)
                    status = "رائع! المستوى $level ⚡"
                }
            }
            // Missed ball
            if (ny > 0.98f) {
                lives -= 1
                if (lives <= 0) {
                    playing = false
                    status = "انتهت المحاولات · نتيجتك $score"
                } else {
                    ballX = paddleX; ballY = 0.76f
                    vy = -abs(vy)
                    status = "بقيت $lives محاولات"
                }
            } else {
                ballX = nx
                ballY = ny
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GbCard)
            .border(1.dp, GbSky.copy(0.35f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("النقاط: $score · الأفضل: $best", color = GbGold, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
            Text("❤ $lives  ·  LV $level", color = GbSky, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(250.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF07111E), GbBg)))
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        paddleX = (change.position.x / size.width.toFloat()).coerceIn(0.11f, 0.89f)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Bricks
                bricks.forEach { b ->
                    if (!b.alive) return@forEach
                    val x = (b.col / cols.toFloat()) * w + 4f
                    val bw = (w / cols.toFloat()) - 8f
                    val y = (0.08f + b.row * 0.08f) * h
                    val bh = 0.06f * h
                    val col = when {
                        b.bonus -> GbGold
                        b.row == 0 -> GbCrimson
                        b.row == 1 -> GbViolet
                        b.row == 2 -> GbSky
                        else -> GbEmerald
                    }
                    drawRoundRect(col, Offset(x, y), Size(bw, bh), CornerRadius(6f, 6f))
                }
                // Paddle
                val pw = w * 0.24f
                val px = (paddleX * w - pw / 2f).coerceIn(0f, w - pw)
                drawRoundRect(GbSky, Offset(px, h * 0.87f), Size(pw, 14f), CornerRadius(8f, 8f))
                // Ball
                drawCircle(GbText, radius = 9f, center = Offset(ballX * w, ballY * h))
                drawCircle(GbGold.copy(0.4f), radius = 15f, center = Offset(ballX * w, ballY * h))
            }
        }
        Text(status, color = GbAsh, fontSize = 10.5.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { paddleX = (paddleX - 0.14f).coerceIn(0.11f, 0.89f) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)),
                modifier = Modifier.weight(1f)
            ) { Text("⬅", color = GbText, fontSize = 16.sp) }
            Button(
                onClick = { resetGame() },
                colors = ButtonDefaults.buttonColors(containerColor = GbSky),
                modifier = Modifier.weight(1.4f)
            ) { Text(if (playing) "إعادة" else "▶ ابدأ", color = Color(0xFF06090D), fontWeight = FontWeight.ExtraBold) }
            Button(
                onClick = { paddleX = (paddleX + 0.14f).coerceIn(0.11f, 0.89f) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)),
                modifier = Modifier.weight(1f)
            ) { Text("➡", color = GbText, fontSize = 16.sp) }
        }
    }
}

// ───────────────────────────────────────────────────────────────
// 2) NEON SNAKE PRO (ثعبان النيون المطوّر)
// ───────────────────────────────────────────────────────────────
@Composable
private fun NeonSnakeGame() {
    val ctx = LocalContext.current
    val grid = 14
    var playing by remember { mutableStateOf(false) }
    var score by remember { mutableStateOf(0) }
    var best by remember { mutableStateOf(getGbBest(ctx, "best_snake")) }
    var dir by remember { mutableStateOf(Pair(1, 0)) }
    var snake by remember { mutableStateOf(listOf(Pair(6, 7), Pair(5, 7), Pair(4, 7))) }
    var food by remember { mutableStateOf(Pair(10, 7)) }
    var golden by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("اضغط «ابدأ» وتجنب الحواف أو ذيلك") }

    fun spawnFood(body: List<Pair<Int, Int>>): Pair<Int, Int> {
        repeat(40) {
            val p = Pair(Random.nextInt(1, grid - 1), Random.nextInt(1, grid - 1))
            if (p !in body) return p
        }
        return Pair(2, 2)
    }

    fun startSnake() {
        snake = listOf(Pair(6, 7), Pair(5, 7), Pair(4, 7))
        dir = Pair(1, 0)
        food = spawnFood(snake)
        golden = false
        score = 0
        status = "التفاح الذهبي يعطي +30 نقطة!"
        playing = true
    }

    LaunchedEffect(playing, score) {
        while (playing) {
            val tick = (195L - (score / 40) * 14L).coerceAtLeast(95L)
            delay(tick)
            val head = snake.first()
            val next = Pair(head.first + dir.first, head.second + dir.second)
            val hitWall = next.first !in 0 until grid || next.second !in 0 until grid
            val hitSelf = next in snake
            if (hitWall || hitSelf) {
                playing = false
                status = "اصطدام! النتيجة النهائية: $score"
                break
            }
            val newBody = mutableListOf(next).apply { addAll(snake) }
            if (next == food) {
                score += if (golden) 30 else 10
                best = saveGbBest(ctx, "best_snake", score)
                food = spawnFood(newBody)
                golden = Random.nextInt(4) == 0
            } else {
                newBody.removeAt(newBody.lastIndex)
            }
            snake = newBody
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GbCard)
            .border(1.dp, GbEmerald.copy(0.35f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("النقاط: $score · الأفضل: $best", color = GbGold, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
            Text("الطول: ${snake.size}", color = GbEmerald, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(235.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF071310))
                .border(1.dp, GbEmerald.copy(0.25f), RoundedCornerShape(14.dp))
                .pointerInput(Unit) {
                    detectDragGestures { _, drag ->
                        if (abs(drag.x) > abs(drag.y)) {
                            if (drag.x > 10 && dir.first != -1) dir = Pair(1, 0)
                            else if (drag.x < -10 && dir.first != 1) dir = Pair(-1, 0)
                        } else {
                            if (drag.y > 10 && dir.second != -1) dir = Pair(0, 1)
                            else if (drag.y < -10 && dir.second != 1) dir = Pair(0, -1)
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cellW = size.width / grid
                val cellH = size.height / grid
                // Subtle grid lines
                for (i in 1 until grid) {
                    drawLine(Color.White.copy(0.04f), Offset(i * cellW, 0f), Offset(i * cellW, size.height))
                    drawLine(Color.White.copy(0.04f), Offset(0f, i * cellH), Offset(size.width, i * cellH))
                }
                // Food
                drawCircle(
                    color = if (golden) GbGold else GbCrimson,
                    radius = minOf(cellW, cellH) * 0.4f,
                    center = Offset((food.first + 0.5f) * cellW, (food.second + 0.5f) * cellH)
                )
                // Snake body
                snake.forEachIndexed { idx, p ->
                    drawRoundRect(
                        color = if (idx == 0) GbText else GbEmerald.copy(alpha = (1f - idx * 0.03f).coerceAtLeast(0.45f)),
                        topLeft = Offset(p.first * cellW + 2f, p.second * cellH + 2f),
                        size = Size(cellW - 4f, cellH - 4f),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                }
            }
        }
        Text(status, color = GbAsh, fontSize = 10.5.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { if (dir.first != 1) dir = Pair(-1, 0) }, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, GbEmerald.copy(0.4f))) { Text("⬅", color = GbText) }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { if (dir.second != 1) dir = Pair(0, -1) }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, GbEmerald.copy(0.4f)), contentPadding = PaddingValues(0.dp)) { Text("⬆", color = GbText) }
                OutlinedButton(onClick = { if (dir.second != -1) dir = Pair(0, 1) }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, GbEmerald.copy(0.4f)), contentPadding = PaddingValues(0.dp)) { Text("⬇", color = GbText) }
            }
            OutlinedButton(onClick = { if (dir.first != -1) dir = Pair(1, 0) }, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, GbEmerald.copy(0.4f))) { Text("➡", color = GbText) }
            Button(onClick = { startSnake() }, colors = ButtonDefaults.buttonColors(containerColor = GbEmerald), modifier = Modifier.weight(1.2f)) {
                Text(if (playing) "إعادة" else "ابدأ", color = Color(0xFF06090D), fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
            }
        }
    }
}

// ───────────────────────────────────────────────────────────────
// 3) SPACE JET (تحدي الفضاء)
// ───────────────────────────────────────────────────────────────
private data class SpaceObj(val x: Float, val y: Float, val isStar: Boolean, val speed: Float)

@Composable
private fun SpaceJetGame() {
    val ctx = LocalContext.current
    var playing by remember { mutableStateOf(false) }
    var score by remember { mutableStateOf(0) }
    var best by remember { mutableStateOf(getGbBest(ctx, "best_space")) }
    var shipX by remember { mutableStateOf(0.5f) }
    var objs by remember { mutableStateOf<List<SpaceObj>>(emptyList()) }
    var status by remember { mutableStateOf("تفادَ الشهب واجمع النجوم الذهبية ⭐") }

    fun startSpace() {
        score = 0
        shipX = 0.5f
        objs = emptyList()
        status = "حرّك الطائرة يميناً ويساراً بلمسة إصبعك"
        playing = true
    }

    LaunchedEffect(playing) {
        var tick = 0
        while (playing) {
            delay(32L)
            tick++
            val next = objs.map { it.copy(y = it.y + it.speed) }.filter { it.y < 1.05f }.toMutableList()
            if (tick % 11 == 0) {
                val isStar = Random.nextInt(3) == 0
                next.add(SpaceObj(Random.nextFloat().coerceIn(0.08f, 0.92f), -0.04f, isStar, Random.nextFloat() * 0.015f + 0.016f))
            }
            var crashed = false
            val kept = mutableListOf<SpaceObj>()
            for (o in next) {
                if (o.y in 0.78f..0.90f && abs(o.x - shipX) < 0.09f) {
                    if (o.isStar) {
                        score += 15
                        best = saveGbBest(ctx, "best_space", score)
                    } else {
                        crashed = true
                    }
                } else {
                    kept.add(o)
                }
            }
            if (tick % 20 == 0) {
                score += 1
                best = saveGbBest(ctx, "best_space", score)
            }
            if (crashed) {
                playing = false
                status = "اصطدام بشهاب! نتيجتك: $score"
            }
            objs = kept
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GbCard)
            .border(1.dp, GbViolet.copy(0.35f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("النقاط: $score · الأفضل: $best", color = GbGold, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
            Text("🚀 فضاء", color = GbViolet, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(245.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF060516), Color(0xFF0C1226))))
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        shipX = (change.position.x / size.width.toFloat()).coerceIn(0.08f, 0.92f)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Starfield dots
                for (i in 0..22) {
                    val sx = ((i * 53) % 100) / 100f * w
                    val sy = ((i * 37) % 100) / 100f * h
                    drawCircle(Color.White.copy(0.28f), 2f, Offset(sx, sy))
                }
                // Falling objects
                objs.forEach { o ->
                    if (o.isStar) {
                        drawCircle(GbGold, 10f, Offset(o.x * w, o.y * h))
                        drawCircle(GbGold.copy(0.35f), 17f, Offset(o.x * w, o.y * h))
                    } else {
                        drawCircle(GbCrimson, 14f, Offset(o.x * w, o.y * h))
                        drawCircle(Color(0xFFFFA500).copy(0.6f), 8f, Offset(o.x * w, o.y * h))
                    }
                }
                // Player jet triangle
                val cx = shipX * w
                val cy = h * 0.84f
                val path = Path().apply {
                    moveTo(cx, cy - 26f)
                    lineTo(cx - 18f, cy + 16f)
                    lineTo(cx + 18f, cy + 16f)
                    close()
                }
                drawPath(path, color = GbViolet)
                drawCircle(GbSky, 6f, Offset(cx, cy - 2f))
            }
        }
        Text(status, color = GbAsh, fontSize = 10.5.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { shipX = (shipX - 0.14f).coerceIn(0.08f, 0.92f) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)), modifier = Modifier.weight(1f)) { Text("⬅", color = GbText, fontSize = 16.sp) }
            Button(onClick = { startSpace() }, colors = ButtonDefaults.buttonColors(containerColor = GbViolet), modifier = Modifier.weight(1.4f)) { Text(if (playing) "إعادة" else "▶ انطلاق", color = Color(0xFF06090D), fontWeight = FontWeight.ExtraBold) }
            Button(onClick = { shipX = (shipX + 0.14f).coerceIn(0.08f, 0.92f) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)), modifier = Modifier.weight(1f)) { Text("➡", color = GbText, fontSize = 16.sp) }
        }
    }
}

// ───────────────────────────────────────────────────────────────
// 4) TRIVIA BLITZ (مسابقة الجزائر والثقافة السريعة)
// ───────────────────────────────────────────────────────────────
private data class QuizQ(val q: String, val opts: List<String>, val answer: Int, val tag: String)

private val QUIZ_BANK = listOf(
    QuizQ("ما هي عاصمة الجزائر؟", listOf("وهران", "الجزائر", "قسنطينة", "عنابة"), 1, "🇩🇿 الجزائر"),
    QuizQ("في أي سنة استقلت الجزائر؟", listOf("1954", "1960", "1962", "1965"), 2, "🇩🇿 تاريخ"),
    QuizQ("كم عدد ولايات الجزائر حالياً؟", listOf("48", "54", "58", "62"), 2, "🇩🇿 جغرافيا"),
    QuizQ("كم عدد سور القرآن الكريم؟", listOf("110", "112", "114", "116"), 2, "🕌 قرآن"),
    QuizQ("ما هي أطول سورة في القرآن؟", listOf("آل عمران", "النساء", "البقرة", "المائدة"), 2, "🕌 قرآن"),
    QuizQ("كم مرة فازت الجزائر بكأس أمم إفريقيا؟", listOf("مرة واحدة", "مرتان", "3 مرات", "4 مرات"), 1, "⚽ رياضة"),
    QuizQ("أي ولاية تُلقب بجوهرة الساورة؟", listOf("بشار", "أدرار", "النعامة", "تندوف"), 0, "🇩🇿 الجزائر"),
    QuizQ("ما هي أكبر دولة إفريقية مساحةً؟", listOf("مصر", "الكونغو", "الجزائر", "السودان"), 2, "🌍 جغرافيا"),
    QuizQ("كم عدد أركان الإسلام؟", listOf("4", "5", "6", "7"), 1, "🕌 إسلام"),
    QuizQ("من هو مؤسس الدولة الجزائرية الحديثة؟", listOf("الأمير عبد القادر", "ابن باديس", "أحمد باي", "العربي بن مهيدي"), 0, "🇩🇿 تاريخ"),
    QuizQ("ما اسم مدينة الجسور المعلقة؟", listOf("تلمسان", "قسنطينة", "سطيف", "بجاية"), 1, "🇩🇿 الجزائر"),
    QuizQ("في أي سنة اندلعت الثورة التحريرية الجزائرية؟", listOf("1945", "1952", "1954", "1956"), 2, "🇩🇿 تاريخ")
)

@Composable
private fun TriviaBlitzGame() {
    val ctx = LocalContext.current
    var qIndex by remember { mutableStateOf(0) }
    var shuffled by remember { mutableStateOf(QUIZ_BANK.shuffled()) }
    var score by remember { mutableStateOf(0) }
    var best by remember { mutableStateOf(getGbBest(ctx, "best_trivia")) }
    var combo by remember { mutableStateOf(0) }
    var timeLeft by remember { mutableStateOf(15) }
    var selected by remember { mutableStateOf(-1) }
    var finished by remember { mutableStateOf(false) }

    val current = shuffled[qIndex.coerceIn(0, shuffled.lastIndex)]

    LaunchedEffect(qIndex, finished, selected) {
        if (!finished && selected == -1) {
            timeLeft = 15
            while (timeLeft > 0 && selected == -1) {
                delay(1000L)
                timeLeft -= 1
            }
            if (timeLeft == 0 && selected == -1) {
                combo = 0
                selected = -2 // timeout
            }
        }
    }

    fun restart() {
        shuffled = QUIZ_BANK.shuffled()
        qIndex = 0
        score = 0
        combo = 0
        selected = -1
        finished = false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GbCard)
            .border(1.dp, GbGold.copy(0.35f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("النقاط: $score · الأفضل: $best", color = GbGold, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
            Text(if (finished) "انتهت!" else "⏱ ${timeLeft}ث · 🔥 x$combo", color = if (timeLeft <= 4) GbCrimson else GbEmerald, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
        if (!finished) {
            LinearProgressIndicator(
                progress = { (timeLeft / 15f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                color = if (timeLeft <= 4) GbCrimson else GbGold,
                trackColor = Color.White.copy(0.1f)
            )
            Text("${current.tag} · سؤال ${qIndex + 1}/${shuffled.size}", color = GbSky, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(current.q, color = GbText, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))

            current.opts.forEachIndexed { idx, opt ->
                val isAns = idx == current.answer
                val bg = when {
                    selected == -1 -> Color(0xFF1A2230)
                    isAns -> GbEmerald.copy(0.28f)
                    idx == selected -> GbCrimson.copy(0.28f)
                    else -> Color(0xFF1A2230).copy(0.5f)
                }
                val brd = when {
                    selected == -1 -> Color.White.copy(0.12f)
                    isAns -> GbEmerald
                    idx == selected -> GbCrimson
                    else -> Color.White.copy(0.06f)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(bg)
                        .border(1.dp, brd, RoundedCornerShape(12.dp))
                        .clickable(enabled = selected == -1) {
                            selected = idx
                            if (idx == current.answer) {
                                combo += 1
                                score += 10 + (combo * 2) + timeLeft
                                best = saveGbBest(ctx, "best_trivia", score)
                            } else {
                                combo = 0
                            }
                        }
                        .padding(vertical = 11.dp, horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(opt, color = GbText, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }

            if (selected != -1) {
                Button(
                    onClick = {
                        if (qIndex + 1 >= shuffled.size) finished = true
                        else {
                            qIndex += 1
                            selected = -1
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GbGold),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (qIndex + 1 >= shuffled.size) "عرض النتيجة" else "السؤال التالي ◀", color = Color(0xFF06090D), fontWeight = FontWeight.ExtraBold)
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🏆 أحسنت! انتهت الجولة", color = GbGold, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Text("نتيجتك النهائية: $score نقطة", color = GbText, fontSize = 14.sp)
                Text("أعلى رقم مسجل: $best", color = GbEmerald, fontSize = 12.sp)
                Button(onClick = { restart() }, colors = ButtonDefaults.buttonColors(containerColor = GbGold)) {
                    Text("جولة جديدة", color = Color(0xFF06090D), fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
