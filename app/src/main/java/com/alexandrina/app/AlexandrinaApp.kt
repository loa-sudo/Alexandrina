package com.alexandrina.app

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class AlexandrinaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
