package com.pockettravel.feature.ai

import android.util.Log
import com.pockettravel.core.data.ConversationRepository
import com.pockettravel.core.data.ConversationSearchResult
import com.pockettravel.core.data.crypto.HistoryReader
import kotlinx.coroutines.CancellationException

// Solo il tipo dell'errore: l'eccezione può citare testi della cronologia.
internal fun logSearchFailure(error: Exception) {
    Log.w("HistorySearch", "Ricerca nella cronologia non riuscita: ${error.javaClass.name}")
}

/** Lo stato dopo una ricerca: [failed] la segna come non riuscita, altrimenti [results] sono i risultati. */
internal fun HistoryUiState.Unlocked.withSearch(results: List<ConversationSearchResult>?, failed: Boolean) =
    copy(results = results, searchFailed = failed)

/**
 * I risultati della ricerca; null con la ricerca vuota. Una ricerca che non riesce (conversazioni non leggibili) non trova
 * niente, e [onFailure] ne riceve l'errore.
 */
@Suppress("TooGenericExceptionCaught") // Qualunque errore della ricerca si segnala con [onFailure] e non trova niente.
internal suspend fun ConversationRepository.searchOrNull(
    reader: HistoryReader,
    query: String,
    onFailure: (Exception) -> Unit = ::logSearchFailure,
): List<ConversationSearchResult>? {
    if (query.isBlank()) return null
    return try {
        search(reader, query)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        onFailure(error)
        emptyList()
    }
}
