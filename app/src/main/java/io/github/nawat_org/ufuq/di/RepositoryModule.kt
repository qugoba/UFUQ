package io.github.nawat_org.ufuq.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.nawat_org.ufuq.data.repository.DownloadRepositoryImpl
import io.github.nawat_org.ufuq.data.repository.MediaInfoRepositoryImpl
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import io.github.nawat_org.ufuq.domain.repository.MediaInfoRepository

@Module
@InstallIn(SingletonComponent::class)
interface RepositoryModule {
    @Binds
    fun bindMediaInfoRepository(impl: MediaInfoRepositoryImpl): MediaInfoRepository

    @Binds
    fun bindDownloadRepository(impl: DownloadRepositoryImpl): DownloadRepository
}
