package io.legado.app.help.book

import io.legado.app.constant.AppPattern
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book

/**
 * Rizum: shelf groups by book source. A book that joins the shelf without a group goes to the first shelf group
 * (in shelf order) whose name is part of its source's name or one of the source's groups, e.g. a group 「晋江」 takes
 * the books of 「🏷晋江文学」. Nothing matches: the book stays ungrouped, as upstream.
 */
object RizumShelfGroups {

    fun assign(book: Book) {
        if (book.group != 0L) return
        val source = appDb.bookSourceDao.getBookSource(book.origin) ?: return
        val names = listOf(source.bookSourceName) +
            source.bookSourceGroup.orEmpty().split(AppPattern.splitGroupRegex)
        appDb.bookGroupDao.all.firstOrNull { group ->
            group.groupId > 0 && group.groupName.isNotBlank() && names.any { it.contains(group.groupName) }
        }?.let { book.group = it.groupId }
    }
}
