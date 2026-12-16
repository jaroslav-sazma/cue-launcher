package app.cue.launcher.tv.news

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.cue.launcher.tv.helper.HelperBootWorker
import app.cue.launcher.tv.settings.NewsCredential
import app.cue.launcher.tv.settings.TvSettingsRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import okhttp3.OkHttp as OkHttpPlatform
import java.util.concurrent.TimeUnit

// The TV launcher's one background job (03-IMPLEMENTACE.md §1, §3.3): the News cache, refreshed
// once a day while there is a network, and once more right after a key is entered or the catalogue
// country changed. It reads what it needs, makes a few requests and ends; the UI reads only the cache
// it leaves.
@AssistedInject
class NewsRefreshWorker(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: TvSettingsRepository,
    private val news: NewsDao,
    private val scheduler: NewsScheduler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Trap: the screen drops the job only when it sees a turned-down or unreadable key, and never
        // for a key that is gone — a store reset for corruption, an edit — so a run that finds no
        // usable key drops the job itself instead of waking the process daily for nothing.
        val credential = settings.newsCredential()
        val services = installedServices(installedTvPackages(applicationContext)).keys
        return when {
            credential == null -> {
                scheduler.cancel()
                Result.success()
            }
            services.isEmpty() -> Result.success()
            else -> refresh(credential, services)
        }
    }

    private suspend fun refresh(credential: NewsCredential, services: Set<String>): Result {
        val client = newsHttpClient(applicationContext)
        val api = NewsApi(client, newsBaseUrlOverride(applicationContext))
        val locale = applicationContext.resources.configuration.locales[0]
        val outcome = try {
            NewsRun(api, NewsRefresher(api, news), settings)
                .run(
                    credential = credential,
                    installed = services,
                    language = apiLanguageOf(locale.language),
                    tvCountry = systemTvCountry(applicationContext),
                    // A retry of the forced run asks only for what its first attempt did not store.
                    force = inputData.getBoolean(KEY_FORCE, false) && runAttemptCount == 0,
                )
        } finally {
            client.close()
        }
        val result = newsWorkResultOf(outcome, runAttemptCount) { settings.markNewsKeyRejected(credential.sealed) }
        return when (result) {
            NewsWorkResult.Success -> Result.success()
            NewsWorkResult.Retry -> Result.retry()
            NewsWorkResult.Failure -> Result.failure()
        }
    }

    @AssistedFactory
    fun interface Factory {
        fun create(context: Context, params: WorkerParameters): NewsRefreshWorker
    }

    companion object {
        const val KEY_FORCE = "force"
    }
}

// The workers take their dependencies from the graph, so WorkManager builds them through this factory.
// Trap: a job is stored under its worker's class name, which therefore must not change; a name it
// does not know falls through to WorkManager's own reflective factory.
@Inject
class TvWorkerFactory(
    private val newsRefresh: NewsRefreshWorker.Factory,
    private val helperBoot: HelperBootWorker.Factory,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        NewsRefreshWorker::class.java.name -> newsRefresh.create(appContext, workerParameters)
        HelperBootWorker::class.java.name -> helperBoot.create(appContext, workerParameters)
        else -> null
    }
}

enum class NewsWorkResult { Success, Retry, Failure }

// A turned-down key is marked so, which drops the job and tells the settings; the month's quota gone,
// tomorrow's run tries again on its own; anything else is retried a few times.
suspend fun newsWorkResultOf(
    outcome: RefreshOutcome,
    runAttemptCount: Int,
    markKeyRejected: suspend () -> Unit,
): NewsWorkResult = when (outcome) {
    is RefreshOutcome.Done, RefreshOutcome.NoCountry -> NewsWorkResult.Success
    RefreshOutcome.KeyRejected -> {
        markKeyRejected()
        NewsWorkResult.Failure
    }
    RefreshOutcome.QuotaExceeded -> NewsWorkResult.Failure
    RefreshOutcome.Failed, RefreshOutcome.Refused ->
        if (runAttemptCount < MAX_ATTEMPTS) NewsWorkResult.Retry else NewsWorkResult.Failure
}

private const val MAX_ATTEMPTS = 3

// The daily job's first run waits a day, so a usable key over a cache never filled — a new install,
// a schema change that started it empty — would leave News and Discover empty that long. The screen
// then asks for the refresh at once, but at most once an hour, so a refresh that keeps failing, or
// a cache that stays empty, never turns into a loop. A clock set back counts as just now.
fun shouldCatchUp(neverFetched: Boolean, lastTryMillis: Long?, nowMillis: Long): Boolean =
    neverFetched && (lastTryMillis == null || nowMillis - lastTryMillis >= CATCH_UP_GAP_MILLIS)

internal const val CATCH_UP_GAP_MILLIS = 60 * 60 * 1000L

@SingleIn(AppScope::class)
@Inject
class NewsScheduler(private val context: Application) {

    // The first daily run waits a day: the refresh a new key starts (refreshNow) is the only one that
    // runs at once, so the two never fetch the same window side by side.
    fun ensureDaily() {
        val request = PeriodicWorkRequestBuilder<NewsRefreshWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(1, TimeUnit.DAYS)
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
            .build()
        // Trap: KEEP would leave an installed job on the constraints of the build that first enqueued
        // it. UPDATE carries changes over and keeps the job's enqueue time, so calling this on every
        // start never pushes the next run back.
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    // A new key or another catalogue country: one refresh now, whatever the last one fetched. The
    // same key saved again (restart false) leaves one already enqueued or running alone.
    fun refreshNow(restart: Boolean = true) {
        enqueueNow(if (restart) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
    }

    @Volatile
    private var lastCatchUpMillis: Long? = null

    // The screen opened over a cache never filled (see shouldCatchUp). KEEP leaves a refresh that is
    // already enqueued or running alone.
    fun catchUp(neverFetched: Boolean, nowMillis: Long = System.currentTimeMillis()) {
        if (!shouldCatchUp(neverFetched, lastCatchUpMillis, nowMillis)) return
        lastCatchUpMillis = nowMillis
        enqueueNow(ExistingWorkPolicy.KEEP)
    }

    // Trap: a key or a country written to the store changes what the screen watches, and the catch-up
    // it then asks for could enqueue before the explicit refresh that follows, which REPLACE would then
    // cancel mid-run. Called before the write, so that catch-up falls within its hour and only the
    // explicit refresh runs.
    fun holdCatchUp(nowMillis: Long = System.currentTimeMillis()) {
        lastCatchUpMillis = nowMillis
    }

    private fun enqueueNow(policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<NewsRefreshWorker>()
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
            .setInputData(workDataOf(NewsRefreshWorker.KEY_FORCE to true))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, policy, request)
    }

    // No usable key, no job: nothing runs for a key that cannot work.
    fun cancel() {
        WorkManager.getInstance(context).apply {
            cancelUniqueWork(DAILY)
            cancelUniqueWork(NOW)
        }
    }

    private val networkConstraint = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private companion object {
        const val DAILY = "news-daily"
        const val NOW = "news-now"
        const val BACKOFF_MINUTES = 30L
    }
}

// The manifest removes OkHttp's startup initializer, so the context its platform needs arrives here,
// before the client exists.
private fun newsHttpClient(context: Context): HttpClient {
    OkHttpPlatform.initialize(context)
    return HttpClient(OkHttp) { newsClientConfig() }
}

// Ktor's redirect plugin would carry the key's own header to whatever host a 3xx names, so a 3xx
// stays a failure for NewsApi. The OkHttp engine already keeps OkHttp's own redirects off.
internal fun HttpClientConfig<*>.newsClientConfig() {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        connectTimeoutMillis = CONNECT_TIMEOUT_MILLIS
        requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS
        socketTimeoutMillis = REQUEST_TIMEOUT_MILLIS
    }
}

// The packages with a TV launcher entry, which the manifest's queries make visible.
fun installedTvPackages(context: Context): Set<String> = context.packageManager
    .queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
        PackageManager.ResolveInfoFlags.of(0),
    )
    .mapTo(HashSet()) { it.activityInfo.packageName }
private const val CONNECT_TIMEOUT_MILLIS = 10_000L
private const val REQUEST_TIMEOUT_MILLIS = 20_000L
