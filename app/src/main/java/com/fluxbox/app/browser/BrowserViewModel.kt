package com.fluxbox.app.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BrowserViewModel @Inject constructor(private val dao: PageDao) : ViewModel() {
    val bookmarks = dao.bookmarks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val history = dao.history().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun visited(url: String, title: String) = viewModelScope.launch { dao.save(Page(url, false, title)) }

    fun toggleBookmark(url: String, title: String) = viewModelScope.launch {
        if (bookmarks.value.any { it.url == url }) dao.delete(url, true) else dao.save(Page(url, true, title))
    }

    fun delete(page: Page) = viewModelScope.launch { dao.delete(page.url, page.bookmark) }

    fun clearHistory() = viewModelScope.launch { dao.clearHistory() }
}
