package io.github.octy1003.timekeeper

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val MitNoticePaulNoble = """MIT License

Copyright (c) 2019 Paul Noble

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."""

private const val ApacheNotice = """Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with the License. You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the specific language governing permissions and limitations under the License."""

@Composable
fun CreditsScreen(modifier: Modifier = Modifier, onBack: () -> Unit) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader("Credits and licences", onBack)

        SectionTitle("Creators")
        CreditItem(
            "Em (Octy1003)",
            "Loves open-source, designed the UI/UX for Timekeeper",
            "https://github.com/Octy1003",
        )
        CreditItem(
            "Claude (Sonnet 5.5)",
            "LLM trained by Anthropic, wrote most of the code for Timekeeper",
            "https://claude.ai",
        )

        SectionTitle("Built with")
        CreditItem(
            "PTB time servers",
            "Default time reference: Physikalisch-Technische Bundesanstalt, Germany's national metrology institute",
            "https://www.ptb.de",
        )
        CreditItem(
            "world-daylight-map",
            "Land outlines and the day/night map idea by Paul Noble. Land shapes: Natural Earth",
            "https://github.com/pauljnoble/world-daylight-map",
        )
        CreditItem("Material Icons", "By Google", "https://fonts.google.com/icons")
        CreditItem("Jetpack Compose", "Android Open Source Project", "https://developer.android.com/jetpack/compose")

        SectionTitle("Licences")
        LicenseItem(
            "Timekeeper",
            "MIT license",
            "Timekeeper is released under the MIT License. The full text, with the copyright line, is in the LICENSE file of the repository.",
            "https://github.com/Octy1003/timekeeper/blob/HEAD/LICENSE",
        )
        LicenseItem(
            "world-daylight-map",
            "MIT license, Paul Noble",
            MitNoticePaulNoble,
            "https://github.com/pauljnoble/world-daylight-map/blob/HEAD/LICENSE",
        )
        LicenseItem(
            "Natural Earth",
            "Public domain, land outlines",
            "Natural Earth is in the public domain: you can use it for any purpose, and no permission is needed. Made with Natural Earth.",
            "https://www.naturalearthdata.com/about/terms-of-use/",
        )
        LicenseItem(
            "Apache License 2.0",
            "Material Icons and Jetpack Compose",
            ApacheNotice,
            "https://www.apache.org/licenses/LICENSE-2.0",
        )
    }
}

/** Tap to expand the notice; the button then opens the full text in the browser. */
@Composable
internal fun LicenseItem(title: String, detail: String, notice: String, url: String) {
    var open by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { open = !open }
                .padding(vertical = 4.dp),
        ) {
            Text("$title ${if (open) "▴" else "▾"}", fontSize = 15.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold)
            Text(detail, fontSize = 12.sp, fontFamily = AboutMono, color = mutedText())
        }
        if (open) {
            // long-press selects text; the menu that appears has Select all and Copy
            SelectionContainer {
                Text(notice, fontSize = 11.sp, fontFamily = AboutMono, color = mutedText(), modifier = Modifier.padding(top = 4.dp))
            }
            TextButton(
                onClick = { runCatching { uriHandler.openUri(url) } },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text("Open in browser ↗", fontFamily = AboutMono) }
        }
    }
}

@Composable
internal fun CreditItem(title: String, detail: String, url: String) {
    val uriHandler = LocalUriHandler.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            // no browser installed? then nothing happens instead of a crash
            .clickable { runCatching { uriHandler.openUri(url) } }
            .padding(vertical = 4.dp),
    ) {
        Text("$title ↗", fontSize = 15.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold)
        Text(detail, fontSize = 12.sp, fontFamily = AboutMono, color = mutedText())
    }
}
