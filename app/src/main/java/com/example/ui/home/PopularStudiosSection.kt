package com.example.ui.home

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.StudioBrand
import com.example.data.model.StudioBrandsCatalog
import com.example.performance.LocalAdaptiveRuntimeConfig
import com.example.prefs.LocalAppStrings
import com.example.ui.tv.tvFocusable

internal val StudioLogoCardBackground = Color(0xFF222429)

@Composable
fun PopularStudiosShelves(
    studioCounts: Map<String, Int>,
    onBrandClick: (StudioBrand) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        StudioLogoShelfRow(
            title = strings.popularNetworks,
            brands = StudioBrandsCatalog.popularNetworks,
            studioCounts = studioCounts,
            sectionTag = "popular_networks_section",
            carouselTag = "popular_networks_carousel",
            onBrandClick = onBrandClick
        )

        StudioLogoShelfRow(
            title = strings.popularCompanies,
            brands = StudioBrandsCatalog.popularCompanies,
            studioCounts = studioCounts,
            sectionTag = "popular_companies_section",
            carouselTag = "popular_companies_carousel",
            onBrandClick = onBrandClick
        )
    }
}

@Composable
private fun StudioLogoShelfRow(
    title: String,
    brands: List<StudioBrand>,
    studioCounts: Map<String, Int>,
    sectionTag: String,
    carouselTag: String,
    onBrandClick: (StudioBrand) -> Unit
) {
    val runtimeConfig = LocalAdaptiveRuntimeConfig.current
    val horizontalPad = if (runtimeConfig.isAndroidTv) 28.dp else 16.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(sectionTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPad, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(carouselTag)
        ) {
            items(
                items = brands,
                key = { it.id }
            ) { brand ->
                StudioLogoCardButton(
                    brand = brand,
                    count = studioCounts[brand.id] ?: 0,
                    isAndroidTv = runtimeConfig.isAndroidTv,
                    onClick = { onBrandClick(brand) }
                )
            }
        }
    }
}

@Composable
fun StudioLogoCardButton(
    brand: StudioBrand,
    count: Int,
    isAndroidTv: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardWidth = if (isAndroidTv) 188.dp else 164.dp
    val cardHeight = if (isAndroidTv) 104.dp else 92.dp
    val shape = RoundedCornerShape(6.dp)

    Column(
        modifier = modifier
            .width(cardWidth)
            .clip(shape)
            .tvFocusable(shape = shape, focusScale = 1.03f)
            .clickable { onClick() }
            .testTag("studio_card_${brand.id}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            color = StudioLogoCardBackground,
            shape = shape,
            border = null,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = brand.logoRes),
                    contentDescription = brand.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Text(
                text = brand.name,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (count > 0) {
                Text(
                    text = "· $count",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    maxLines = 1
                )
            }
        }
    }
}
