/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatImageButton

/*
 * A round call button that sits in a slot together with its text label.
 * Showing or hiding the button shows or hides the whole slot, so the label follows.
 */
class SlotImageButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.imageButtonStyle
) : AppCompatImageButton(context, attrs, defStyleAttr) {
    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        (parent as? ViewGroup)?.visibility = visibility
    }
}
