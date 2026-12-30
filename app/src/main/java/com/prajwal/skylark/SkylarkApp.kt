package com.prajwal.skylark

import android.app.Application
import androidx.room.Room
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.prajwal.skylark.data.Db
import com.prajwal.skylark.data.Repository
import com.prajwal.skylark.media.ConcertPlayer
import com.prajwal.skylark.net.AddSource
import com.prajwal.skylark.net.Archives
import com.prajwal.skylark.net.Net

open class SkylarkApp : Application(), SingletonImageLoader.Factory {
    open val net by lazy { Net() }
    val archives by lazy { Archives(net) }
    val addSource by lazy { AddSource(net) }
    open val repository by lazy { Repository(Room.databaseBuilder(this, Db::class.java, "skylark.db").addMigrations(Db.FROM_1_TO_2).build(), net, archives) }

    val concertPlayer by lazy { ConcertPlayer(this, archives) }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { net.client })) }
        .crossfade(true).build()
}
