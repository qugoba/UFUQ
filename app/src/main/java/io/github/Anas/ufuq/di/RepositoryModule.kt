package io.github.Anas.ufuq.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.Anas.ufuq.data.repository.DownloadRepositoryImpl
import io.github.Anas.ufuq.data.repository.MediaInfoRepositoryImpl
import io.github.Anas.ufuq.domain.repository.DownloadRepository
import io.github.Anas.ufuq.domain.repository.MediaInfoRepository

@Module
@InstallIn(SingletonComponent::class)
interface RepositoryModule {
    @Binds
    fun bindMediaInfoRepository(impl: MediaInfoRepositoryImpl): MediaInfoRepository

    @Binds
    fun bindDownloadRepository(impl: DownloadRepositoryImpl): DownloadRepository
}
