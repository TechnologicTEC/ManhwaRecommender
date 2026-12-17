package com.manhwarec.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.manhwarec.app.R
import com.manhwarec.catalog.SeriesTrend
import com.manhwarec.history.Day
import com.manhwarec.rec.Recommender
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisGuidelineComponent
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

private val startDayKey = ExtraStore.Key<Int>()
private val labelEveryKey = ExtraStore.Key<Int>()
private val lastXKey = ExtraStore.Key<Int>()
private val floorKey = ExtraStore.Key<Double>()
private val dateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

/** Days between date labels: four labels, one at each end (a label not at an end can get cut off there). */
private fun labelEvery(span: Int) = ceil(span / 3.0).toInt().coerceAtLeast(1)

private fun pad(minY: Double, maxY: Double) = ((maxY - minY) * 0.1).takeIf { it > 0 } ?: (abs(maxY) * 0.05).coerceAtLeast(1.0)

/**
 * Only the range the numbers move in, with a little room above and below (not from zero, which would
 * flatten it). The start may move back a day or two so the date labels land on both ends.
 */
private object PaddedRange : CartesianLayerRangeProvider {
    override fun getMinX(minX: Double, maxX: Double, extraStore: ExtraStore) = maxX - 3 * labelEvery((maxX - minX).toInt())
    override fun getMinY(minY: Double, maxY: Double, extraStore: ExtraStore) = minY - pad(minY, maxY)
    override fun getMaxY(minY: Double, maxY: Double, extraStore: ExtraStore) = maxY + pad(minY, maxY)
}

private fun trendLabel(trend: SeriesTrend, y: Double, precise: Boolean = false): String =
    if (trend.lowerIsBetter) "#${(-y).roundToLong()}" else shortNumber(y.roundToLong().toInt(), precise)

/**
 * One number over the last 90 days, drawn as a terracotta line with the area under it filled, and the
 * latest value labelled. Only days with a real reading are drawn: the line goes straight across a
 * missing day rather than inventing a value for it. A chart position (smaller is better) is drawn
 * upside down, so up always means "doing better".
 */
@Composable
fun TrendChart(trend: SeriesTrend, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(trend) {
        val start = trend.points.first().day
        val span = trend.points.last().day - start
        val sign = if (trend.lowerIsBetter) -1 else 1
        val ys = trend.points.map { it.value * sign }
        producer.runTransaction {
            lineModel { series(x = trend.points.map { it.day - start }, y = ys) }
            extras {
                it[startDayKey] = start
                it[labelEveryKey] = labelEvery(span)
                it[lastXKey] = span
                it[floorKey] = ys.min() - pad(ys.min(), ys.max())
            }
        }
    }
    val dates = remember {
        CartesianValueFormatter { context, x, _ ->
            val start = context.model.extraStore[startDayKey]
            LocalDate.parse(Day.iso(start + x.roundToLong().toInt())).format(dateFormat)
        }
    }
    val numbers = remember(trend.lowerIsBetter) { CartesianValueFormatter { _, y, _ -> trendLabel(trend, y) } }
    val axisText = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 16.sp, fontFamily = Manrope, fontWeight = FontWeight.Medium)
    val axisLabel = rememberAxisLabelComponent(style = axisText)
    val guideline = rememberAxisGuidelineComponent(fill = Fill(colors.outline), thickness = 1.dp, shape = RectangleShape)
    val line = LineCartesianLayer.rememberLine(
        fill = LineCartesianLayer.LineFill.single(Fill(colors.primary)),
        stroke = LineCartesianLayer.LineStroke.Continuous(thickness = 2.5.dp),
        // Straight from reading to reading, as in the design: a curve would suggest values between days.
        interpolator = LineCartesianLayer.Interpolator.Sharp,
        areaFill = LineCartesianLayer.AreaFill.single(Fill(colors.primary), splitY = { it[floorKey] }),
    )
    val dot = rememberShapeComponent(fill = Fill(colors.primary), shape = CircleShape, strokeFill = Fill(colors.surface), strokeThickness = 3.dp)
    val markerLabel = rememberTextComponent(
        style = TextStyle(color = colors.surface, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = Manrope, fontWeight = FontWeight.ExtraBold),
        padding = Insets(horizontal = 8.dp, vertical = 4.dp),
        margins = Insets(bottom = 6.dp),
        background = rememberShapeComponent(fill = Fill(colors.onSurface), shape = RoundedCornerShape(8.dp)),
    )
    val marker = rememberDefaultCartesianMarker(
        label = markerLabel,
        valueFormatter = remember(trend.lowerIsBetter) {
            DefaultCartesianMarker.ValueFormatter { _, targets ->
                val y = (targets.firstOrNull() as? LineCartesianLayerMarkerTarget)?.points?.firstOrNull()?.entry?.y ?: 0.0
                trendLabel(trend, y, precise = true)
            }
        },
        labelPosition = DefaultCartesianMarker.LabelPosition.AbovePoint,
        indicator = { dot },
        indicatorSize = 12.dp,
        guideline = null,
    )
    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberLineCartesianLayer(LineCartesianLayer.LineProvider.series(line), rangeProvider = PaddedRange),
            startAxis = VerticalAxis.rememberStart(
                line = null, label = axisLabel, tick = null, guideline = guideline, valueFormatter = numbers,
                itemPlacer = remember { VerticalAxis.ItemPlacer.count(count = { 3 }) },
            ),
            bottomAxis = HorizontalAxis.rememberBottom(
                line = null, label = axisLabel, tick = null, guideline = null, valueFormatter = dates,
                itemPlacer = remember { HorizontalAxis.ItemPlacer.aligned(spacing = { it[labelEveryKey] }, addExtremeLabelPadding = true) },
            ),
            persistentMarkers = { extras -> marker at extras[lastXKey] },
            // One step per day, also when readings are a few days apart.
            getXStep = { 1.0 },
        ),
        modelProducer = producer,
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
        modifier = modifier.fillMaxWidth().height(190.dp),
    )
}

/** The chart's empty state: a dashed ghost line under a "Not enough history yet" message. */
@Composable
fun TrendChartEmpty(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().height(150.dp)) {
        Canvas(Modifier.matchParentSize().padding(start = 40.dp, top = 8.dp, bottom = 14.dp)) {
            listOf(0f, 0.5f, 1f).forEach { f ->
                drawLine(colors.outline, Offset(0f, size.height * f), Offset(size.width, size.height * f), strokeWidth = 1.dp.toPx())
            }
            val path = Path().apply {
                moveTo(0f, size.height * 0.62f)
                cubicTo(size.width * 0.3f, size.height * 0.42f, size.width * 0.65f, size.height * 0.48f, size.width, size.height * 0.3f)
            }
            drawPath(path, colors.onSurfaceVariant, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))))
        }
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 24.dp).background(colors.surfaceContainerHigh, RoundedCornerShape(14.dp)).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AppIcon(R.drawable.ic_trend, null, size = 20.dp, tint = colors.onSurfaceVariant)
            Text("Not enough history yet", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), textAlign = TextAlign.Center)
            Text(
                "The chart appears once the nightly update has seen this series on a few days.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
}
