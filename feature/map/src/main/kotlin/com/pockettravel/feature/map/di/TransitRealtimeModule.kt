package com.pockettravel.feature.map.di

import com.pockettravel.feature.map.HttpShortLinkExpander
import com.pockettravel.feature.map.HttpTransitRealtimeClient
import com.pockettravel.feature.map.ShortLinkExpander
import com.pockettravel.feature.map.TransitRealtimeClient
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Chi chiede dati in rete: i feed GTFS-RT del tabellone (TransitRealtimeLoader) e i link brevi del Navigatore. */
@Module
@InstallIn(SingletonComponent::class)
abstract class TransitRealtimeModule {
    @Binds
    abstract fun bindTransitRealtimeClient(client: HttpTransitRealtimeClient): TransitRealtimeClient

    @Binds
    abstract fun bindShortLinkExpander(expander: HttpShortLinkExpander): ShortLinkExpander
}
