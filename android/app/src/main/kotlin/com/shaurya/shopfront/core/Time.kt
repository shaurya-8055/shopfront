package com.shaurya.shopfront.core

import java.time.ZoneId

/** The shop's clock. Shop hours and the nightly update window are both evaluated here, whatever the device zone says. */
val IST: ZoneId = ZoneId.of("Asia/Kolkata")
