package com.example.hushtape.navigation

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R
import com.example.hushtape.ui.components.ElasticTabBar
import com.example.hushtape.ui.theme.SurfaceGray

internal enum class MainTab(val title: String, @param:DrawableRes val icon: Int) {
    Home("录音", R.drawable.ms_dashboard),
    Tasks("转写任务", R.drawable.ms_file_open),
    Settings("设置", R.drawable.ms_more)
}

@Composable
internal fun MainNavigationBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    ElasticTabBar(
        selected = selected.ordinal,
        count = MainTab.entries.size,
        onSelect = { onSelect(MainTab.entries[it]) },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        height = 55.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        indicatorColor = SurfaceGray,
        shadowElevation = 4.dp
    ) { index, color, modifier ->
        val tab = MainTab.entries[index]
        NavLabel(tab.title, tab.icon, color, modifier)
    }
}

@Composable
private fun NavLabel(label: String, @DrawableRes art: Int, color: Color, modifier: Modifier) {
    Column(
        modifier.padding(top = 3.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painterResource(art), contentDescription = null, Modifier.size(24.dp),
            colorFilter = ColorFilter.tint(color)
        )
        Text(
            label,
            color = color,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
