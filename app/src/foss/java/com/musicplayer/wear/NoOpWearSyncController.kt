package com.musicplayer.wear

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoOpWearSyncController @Inject constructor() : WearSyncController {
    override fun start() = Unit
    override fun syncAllNow() = Unit
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FossWearModule {
    @Binds
    @Singleton
    abstract fun bindWearSyncController(impl: NoOpWearSyncController): WearSyncController
}
