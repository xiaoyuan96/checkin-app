package com.xian.gehui

import com.journeyapps.barcodescanner.CaptureActivity

/** 竖屏扫码载体：ZXing 默认扫码页为横屏，这里继承并锁定为竖屏 */
class PortraitCaptureActivity : CaptureActivity()
