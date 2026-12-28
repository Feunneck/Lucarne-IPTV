package io.lucarne.tv.data

import okhttp3.OkHttpClient

object Http {
    val shared: OkHttpClient by lazy { OkHttpClient.Builder().addInterceptor(Demo).build() }
}
