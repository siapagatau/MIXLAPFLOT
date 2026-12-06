package com.kendang.realpads

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

// Bentuk BERSAMA seluruh app. Semua tombol = persegi bersudut membulat halus (sama dengan tombol navigasi utama di strip bawah),
// BUKAN kapsul (pill) dan bukan lingkaran. Kartu/panel memakai CardShape, dialog/jendela naik memakai DialogShape.
// Jangan menulis RoundedCornerShape(...) baru untuk tombol - pakai BtnShape. Tombol Material3 (Button) WAJIB diberi shape = BtnShape,
// karena bawaan Material3 adalah kapsul.
val BtnShape = RoundedCornerShape(6.dp)
val CardShape = RoundedCornerShape(8.dp)
val DialogShape = RoundedCornerShape(12.dp)
