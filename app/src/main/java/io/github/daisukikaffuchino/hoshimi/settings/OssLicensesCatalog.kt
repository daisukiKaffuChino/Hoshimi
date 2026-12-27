package io.github.daisukikaffuchino.hoshimi.settings

/**
 * Structured open-source license catalog for Hoshimi and its third-party runtime dependencies.
 */
data class OssLibraryNotice(
    val id: String,
    val name: String,
    val author: String,
    val licenseName: String,
    val projectUrl: String,
    val licenseBody: String
)

object OssLicensesCatalog {

    private const val APACHE_2_NOTICE = """Apache License
Version 2.0, January 2004
http://www.apache.org/licenses/

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License."""

    private const val MITNC_1_1_NOTICE = """MIT + No Capture License (MITNC-1.1)
SPDX-License-Identifier: LicenseRef-MITNC-1.1
Source-Available License (Not OSI Open Source)

Copyright (c) 2026 daisukiKaffuChino

本项目采用 MIT + No Capture License (MITNC-1.1) 协议发布。
除协议第 2 条界定的受排除主体（Excluded Party）外，任何个人或组织均可免费使用、复制、修改、合并、发布、分发、再许可及销售本作品，前提是在副本及衍生制品中保留版权声明与本协议完整条款。

完整协议正文请参阅项目仓库 LICENSE 文件：
https://github.com/daisukiKaffuChino/Hoshimi/blob/main/LICENSE"""

    val appNotice = OssLibraryNotice(
        id = "oss_hoshimi",
        name = "Hoshimi",
        author = "Github@daisukiKaffuChino",
        licenseName = "MITNC-1.1",
        projectUrl = "https://github.com/daisukiKaffuChino/Hoshimi",
        licenseBody = MITNC_1_1_NOTICE
    )

    val thirdPartyNotices: List<OssLibraryNotice> = listOf(
        OssLibraryNotice(
            id = "oss_androidx_core",
            name = "AndroidX Core / Activity / Fragment / Lifecycle",
            author = "The Android Open Source Project",
            licenseName = "Apache License 2.0",
            projectUrl = "https://developer.android.com/jetpack/androidx",
            licenseBody = "Copyright (C) The Android Open Source Project\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_androidx_ui",
            name = "AndroidX AppCompat / RecyclerView / ViewPager2 / ConstraintLayout",
            author = "The Android Open Source Project",
            licenseName = "Apache License 2.0",
            projectUrl = "https://developer.android.com/jetpack/androidx",
            licenseBody = "Copyright (C) The Android Open Source Project\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_androidx_web",
            name = "AndroidX WebKit / Browser / Biometric",
            author = "The Android Open Source Project",
            licenseName = "Apache License 2.0",
            projectUrl = "https://developer.android.com/jetpack/androidx",
            licenseBody = "Copyright (C) The Android Open Source Project\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_androidx_data",
            name = "AndroidX Room & DataStore",
            author = "The Android Open Source Project",
            licenseName = "Apache License 2.0",
            projectUrl = "https://developer.android.com/jetpack/androidx",
            licenseBody = "Copyright (C) The Android Open Source Project\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_material",
            name = "Material Components for Android",
            author = "Google LLC",
            licenseName = "Apache License 2.0",
            projectUrl = "https://github.com/material-components/material-components-android",
            licenseBody = "Copyright (C) Google LLC\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_material_symbols",
            name = "Material Symbols Rounded",
            author = "Google Fonts",
            licenseName = "Apache License 2.0",
            projectUrl = "https://fonts.google.com/icons",
            licenseBody = "Copyright (C) Google LLC\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_hilt",
            name = "Dagger Hilt",
            author = "The Dagger Authors",
            licenseName = "Apache License 2.0",
            projectUrl = "https://dagger.dev/hilt/",
            licenseBody = "Copyright (C) The Dagger Authors\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_kotlin",
            name = "Kotlin Standard Library & Coroutines",
            author = "JetBrains s.r.o.",
            licenseName = "Apache License 2.0",
            projectUrl = "https://github.com/JetBrains/kotlinx.coroutines",
            licenseBody = "Copyright 2000-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_okhttp",
            name = "OkHttp",
            author = "Square, Inc.",
            licenseName = "Apache License 2.0",
            projectUrl = "https://square.github.io/okhttp/",
            licenseBody = "Copyright 2019 Square, Inc.\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_zxing",
            name = "ZXing Core",
            author = "ZXing Authors",
            licenseName = "Apache License 2.0",
            projectUrl = "https://github.com/zxing/zxing",
            licenseBody = "Copyright (C) ZXing Authors\n\n$APACHE_2_NOTICE"
        ),
        OssLibraryNotice(
            id = "oss_vconsole",
            name = "vConsole",
            author = "Tencent",
            licenseName = "MIT License",
            projectUrl = "https://github.com/Tencent/vConsole",
            licenseBody = """
                MIT License

                Copyright (C) 2017 THL A29 Limited, a Tencent company. All rights reserved.

                Permission is hereby granted, free of charge, to any person obtaining a copy
                of this software and associated documentation files (the "Software"), to deal
                in the Software without restriction, including without limitation the rights
                to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
                copies of the Software, and to permit persons to whom the Software is
                furnished to do so, subject to the following conditions:

                The above copyright notice and this permission notice shall be included in all
                copies or substantial portions of the Software.

                THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
                IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
                FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
                AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
                LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
                OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
                SOFTWARE.
            """.trimIndent()
        ),
        OssLibraryNotice(
            id = "oss_wenkai_font",
            name = "Hoshimi WenKai Light (Subset)",
            author = "LXGW & The Klee Project Authors",
            licenseName = "SIL Open Font License 1.1",
            projectUrl = "https://github.com/lxgw/LxgwWenKaiGB",
            licenseBody = """
                Derived 131-glyph subset from LXGW WenKai GB Light v1.530.
                Reserved Font Names have been removed and renamed to Hoshimi WenKai Light in compliance with SIL OFL 1.1.
                Full license file is bundled at assets/licenses/OFL.txt.

                Copyright 2022-2026 LXGW (https://github.com/lxgw/LxgwWenKaiGB)
                Copyright 2020 The Klee Project Authors (https://github.com/fontworks-fonts/Klee)

                Licensed under the SIL Open Font License, Version 1.1 (26 February 2007).
                https://openfontlicense.org
            """.trimIndent()
        )
    )
}
