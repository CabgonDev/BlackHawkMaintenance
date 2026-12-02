package com.cabgon.blackhawk.ui.inspection

import android.view.View
import com.cabgon.blackhawk.data.inspection.InspectionAccessPolicy
import com.cabgon.blackhawk.data.user.UserSessionPolicy
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.google.firebase.auth.FirebaseAuth

internal object InspectionDeletionUi {
    fun bind(button: View?, createdByUid: String?, onDelete: () -> Unit) {
        if (button == null) return
        fun isAllowed(): Boolean {
            val uid = FirebaseAuth.getInstance().currentUser?.uid
            // Read again for every click so a previous bind cannot preserve an old account or role.
            val profile = UserSessionStore(button.context).getProfile() ?: return false
            return UserSessionPolicy.isApproved(profile.uid, uid, profile.status) &&
                InspectionAccessPolicy.canDelete(createdByUid, uid, profile.role)
        }
        button.visibility = if (isAllowed()) View.VISIBLE else View.GONE
        button.setOnClickListener {
            if (isAllowed()) onDelete() else button.visibility = View.GONE
        }
    }
}
