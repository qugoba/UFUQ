package io.github.nawat_org.ufuq.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.nawat_org.ufuq.data.storage.TaskWorkspace
import io.github.nawat_org.ufuq.data.vault.VaultStore
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

/** Working folders of vault downloads: `filesDir/vault-tmp/<taskId>`, internal storage only (§6H.5). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class VaultWorkspace

@Module
@InstallIn(SingletonComponent::class)
object VaultModule {

    @Provides
    @Singleton
    fun provideVaultStore(@ApplicationContext context: Context): VaultStore = VaultStore { File(context.filesDir, "vault") }

    @Provides
    @Singleton
    @VaultWorkspace
    fun provideVaultWorkspace(@ApplicationContext context: Context): TaskWorkspace =
        TaskWorkspace { File(context.filesDir, "vault-tmp") }
}
