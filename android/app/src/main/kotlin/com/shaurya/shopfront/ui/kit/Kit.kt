package com.shaurya.shopfront.ui.kit

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shaurya.shopfront.R
import com.shaurya.shopfront.ui.theme.Brand

/** The header gradient: 160 degrees, royal to blue (top-left to bottom-right, leaning down). */
fun Modifier.brandGradient(): Modifier = drawBehind {
    drawRect(Brush.linearGradient(listOf(Brand.Royal, Brand.Blue), start = Offset.Zero, end = Offset(size.width * 0.35f, size.height)))
}

@Composable
fun BrandMark(size: Dp = 40.dp) {
    Image(painterResource(R.drawable.ic_brand_book), contentDescription = null, modifier = Modifier.size(size))
}

@Composable
fun BrandTitle(compact: Boolean = false) {
    Column {
        Text(
            stringResource(R.string.shop_name),
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
        )
        if (!compact) Text(stringResource(R.string.shop_tagline), color = Brand.Sky, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(modifier.size(20.dp).background(Brand.Coral, CircleShape), contentAlignment = Alignment.Center) {
        Text(if (count > 99) "99+" else count.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.W700)
    }
}

@Composable
fun Tag(text: String, color: Color = Brand.Coral) {
    Text(
        text,
        color = Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.W700,
        modifier = Modifier.background(color, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun PricePill(text: String) {
    Text(
        text,
        color = Brand.Blue,
        fontWeight = FontWeight.W800,
        modifier = Modifier.background(Brand.Ice, MaterialTheme.shapes.extraSmall).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradientTopBar(
    title: String,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(title, fontWeight = FontWeight.W800) },
        modifier = Modifier.brandGradient(),
        navigationIcon = navigationIcon,
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = Color.White,
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White,
        ),
    )
}

/** Slim gradient strip with the shop mark and name, for the full-screen tablet screens. Takes the top and side insets itself. */
@Composable
fun BrandHeader(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().brandGradient()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandMark(32.dp)
        BrandTitle(compact = true)
    }
}

/** Top-40% gradient hero for the chooser and sign-in screens. Call inside a full-height Column. */
@Composable
fun ColumnScope.BrandHero() {
    Column(
        Modifier.fillMaxWidth().weight(0.4f).brandGradient().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandMark(64.dp)
        BrandTitle()
    }
}
