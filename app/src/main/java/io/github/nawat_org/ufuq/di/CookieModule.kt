package io.github.nawat_org.ufuq.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.nawat_org.ufuq.data.cookies.CookieStore
import io.github.nawat_org.ufuq.data.cookies.TinkCookieCipher
import java.io.File
import javax.inject.Singleton

/** Cookies live in `filesDir/cookies/`: internal storage, excluded from backups (SPEC §6F.2). */
@Module
@InstallIn(SingletonComponent::class)
object CookieModule {

    @Provides
    @Singleton
    fun provideCookieStore(@ApplicationContext context: Context): CookieStore {
        val root = File(context.filesDir, "cookies")
        return CookieStore(rootProvider = { root }, cipher = TinkCookieCipher(keysetFile = { File(root, "key") }))
    }
}
