package com.xiaoman.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DiaryScreen(state: AppState) {
    val c = LocalXmColors.current
    Column(Modifier.fillMaxSize()) {
        XmTopBar(
            title = "她的日记",
            onBack = { state.pop() },
            trailing = {
                Text(
                    "只能偶尔翻",
                    fontSize = XmType.caption,
                    color = c.inkSoft,
                    modifier = Modifier.padding(end = 10.dp),
                )
            },
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            if (state.diaryVisibility == XmDiaryVisibility.Off) {
                Text(
                    "现在设置是「不写日记」，这些是以前写的。",
                    fontSize = XmType.caption,
                    color = c.inkSoft,
                    modifier = Modifier.padding(bottom = 18.dp),
                )
            }
            if (!state.diaryOpen) {
                Text(
                    "她的日记关着。设置 → 小满 → 她的日记 可以打开。",
                    fontSize = 14.sp,
                    lineHeight = 24.sp,
                    color = c.inkSoft,
                    modifier = Modifier.fillMaxWidth().padding(top = 60.dp),
                    textAlign = TextAlign.Center,
                )
            } else if (state.diaryEntries.isEmpty()) {
                Text(
                    "她还没写过日记。\n\n（设置 → 数据 → 清空记忆与日记 之后，这里是空的）",
                    fontSize = 14.sp,
                    lineHeight = 24.sp,
                    color = c.inkSoft,
                    modifier = Modifier.fillMaxWidth().padding(top = 60.dp),
                    textAlign = TextAlign.Center,
                )
            } else {
                state.diaryEntries.forEach { entry ->
                    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                        Text(
                            entry.day,
                            fontSize = XmType.caption,
                            color = c.inkSoft,
                            letterSpacing = 0.5.sp,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                        RichDiaryText(entry.text)
                        Text(
                            "—— " + state.displayName,
                            fontSize = XmType.caption,
                            color = c.inkSoft,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "她写给你看的部分，只会偶尔更新。",
                fontSize = 11.sp,
                color = c.inkSoft.copy(alpha = 0.9f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(36.dp))
        }
    }
}

/** **加粗** 的极简渲染：把成对的 ** 变成粗体，其余原样（不引 Markdown 库） */
@Composable
fun RichDiaryText(text: String) {
    val c = LocalXmColors.current
    val styled = remember(text) {
        buildAnnotatedString {
            var i = 0
            while (i < text.length) {
                val start = text.indexOf("**", i)
                if (start < 0) {
                    append(text.substring(i))
                    break
                }
                append(text.substring(i, start))
                val end = text.indexOf("**", start + 2)
                if (end < 0) {
                    append(text.substring(start))
                    break
                }
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(text.substring(start + 2, end))
                }
                i = end + 2
            }
        }
    }
    Text(styled, fontSize = 15.sp, lineHeight = 26.sp, color = c.ink)
}
