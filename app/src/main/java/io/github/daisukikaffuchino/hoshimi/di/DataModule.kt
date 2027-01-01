package io.github.daisukikaffuchino.hoshimi.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.daisukikaffuchino.hoshimi.data.db.HoshimiDatabase
import io.github.daisukikaffuchino.hoshimi.data.db.dao.AiDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.DownloadDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.HistoryDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.PasswordDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SettingRecordDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SiteConfDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.TabDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.UserScriptDao
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.security.AndroidKeyStoreKeyProvider
import io.github.daisukikaffuchino.hoshimi.security.FieldCrypto
import io.github.daisukikaffuchino.hoshimi.security.SecretKeyProvider
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): HoshimiDatabase =
        Room.databaseBuilder(
            context,
            HoshimiDatabase::class.java,
            HoshimiDatabase.DATABASE_NAME
        )
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideBookmarkDao(db: HoshimiDatabase): BookmarkDao = db.bookmarkDao()

    @Provides
    fun provideHistoryDao(db: HoshimiDatabase): HistoryDao = db.historyDao()

    @Provides
    fun provideTabDao(db: HoshimiDatabase): TabDao = db.tabDao()

    @Provides
    fun provideSiteConfDao(db: HoshimiDatabase): SiteConfDao = db.siteConfDao()

    @Provides
    fun provideSettingRecordDao(db: HoshimiDatabase): SettingRecordDao = db.settingRecordDao()

    @Provides
    fun provideUserScriptDao(db: HoshimiDatabase): UserScriptDao = db.userScriptDao()

    @Provides
    fun provideDownloadDao(db: HoshimiDatabase): DownloadDao = db.downloadDao()

    @Provides
    fun providePasswordDao(db: HoshimiDatabase): PasswordDao = db.passwordDao()

    @Provides
    fun provideAiDao(db: HoshimiDatabase): AiDao = db.aiDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile(BrowserPreferences.DATASTORE_NAME) }
        )

    @Provides
    @Singleton
    fun provideSecretKeyProvider(): SecretKeyProvider = AndroidKeyStoreKeyProvider()

    @Provides
    @Singleton
    fun provideFieldCrypto(keyProvider: SecretKeyProvider): FieldCrypto = FieldCrypto(keyProvider)
}
