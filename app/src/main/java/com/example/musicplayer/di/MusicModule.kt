package com.example.musicplayer.di

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.room.Room
import com.example.musicplayer.data.local.MusicDatabase
import com.example.musicplayer.data.mediastore.MediaStoreSource
import com.example.musicplayer.data.backup.BackupRepositoryImpl
import com.example.musicplayer.data.lyrics.LyricsRepositoryImpl
import com.example.musicplayer.data.repository.MusicRepositoryImpl
import com.example.musicplayer.domain.repository.BackupRepository
import com.example.musicplayer.domain.repository.LyricsRepository
import com.example.musicplayer.domain.repository.MusicRepository
import com.example.musicplayer.data.preferences.AppPreferences
import com.example.musicplayer.service.EqualizerManager
import com.example.musicplayer.service.PlayerController
import com.example.musicplayer.service.SevenBandEqProcessor
import com.example.musicplayer.widget.WidgetUpdater
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object MusicModule {

    @Provides
    @Singleton
    fun provideMusicDatabase(@ApplicationContext ctx: Context): MusicDatabase =
        Room.databaseBuilder(ctx, MusicDatabase::class.java, "music_db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    @Singleton
    fun provideMediaStoreSource(@ApplicationContext ctx: Context): MediaStoreSource =
        MediaStoreSource(ctx)

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @Singleton
    fun provideMusicRepository(
        db: MusicDatabase,
        ms: MediaStoreSource,
        playerController: PlayerController,
        @ApplicationContext ctx: Context,
        @ApplicationScope appScope: CoroutineScope,
        equalizerManager: EqualizerManager,
        appPreferences: AppPreferences,
        widgetUpdater: WidgetUpdater
    ): MusicRepository = MusicRepositoryImpl(db, ms, playerController, ctx, appScope, equalizerManager, appPreferences)
        .also { widgetUpdater.init(it) }

    @Provides
    @Singleton
    fun provideSevenBandEqProcessor(): SevenBandEqProcessor = SevenBandEqProcessor()

    @Provides
    @Singleton
    fun provideExoPlayer(
        @ApplicationContext ctx: Context,
        eqProcessor: SevenBandEqProcessor
    ): ExoPlayer {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val trackSelector = DefaultTrackSelector(ctx).apply {
            setParameters(buildUponParameters().setMaxAudioBitrate(Int.MAX_VALUE))
        }
        val customSink = DefaultAudioSink.Builder(ctx)
            .setAudioProcessors(arrayOf(eqProcessor))
            .build()
        val renderersFactory = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>
            ) {
                // Pass our custom sink (with 7-band EQ processor) instead of the default
                super.buildAudioRenderers(
                    context, extensionRendererMode, mediaCodecSelector,
                    enableDecoderFallback, customSink, eventHandler, eventListener, out
                )
            }
        }
        return ExoPlayer.Builder(ctx, renderersFactory)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus= */ true)
            .setHandleAudioBecomingNoisy(true)
            .setSkipSilenceEnabled(false)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                // Assign a real session up front so audio effects (Visualizer, BassBoost, etc.)
                // can attach before playback starts.
                val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audioSessionId = audioManager.generateAudioSessionId()
            }
    }

    @Provides
    @Singleton
    fun provideBackupRepository(impl: BackupRepositoryImpl): BackupRepository = impl

    @Provides
    @Singleton
    fun provideLyricsRepository(impl: LyricsRepositoryImpl): LyricsRepository = impl
}
