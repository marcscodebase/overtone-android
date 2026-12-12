package com.musicplayer.wear

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class GmsWearModule {
    @Binds
    @Singleton
    abstract fun bindWearSyncController(impl: GmsWearSyncController): WearSyncController
}
