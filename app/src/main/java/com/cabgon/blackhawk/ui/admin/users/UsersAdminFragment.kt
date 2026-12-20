package com.cabgon.blackhawk.ui.admin.users

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.FragmentUsersAdminBinding
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator

class UsersAdminFragment : Fragment() {

    private var _b: FragmentUsersAdminBinding? = null
    private val b get() = _b!!
    private var mediator: TabLayoutMediator? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentUsersAdminBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val modes = UsersListFragment.Mode.entries
        b.tabs.tabMode = TabLayout.MODE_SCROLLABLE
        b.pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = modes.size
            override fun createFragment(position: Int) = UsersListFragment.newInstance(modes[position])
        }

        mediator = TabLayoutMediator(b.tabs, b.pager) { tab, pos ->
            tab.text = when (modes[pos]) {
                UsersListFragment.Mode.REGISTRADOS -> "Registrados"
                UsersListFragment.Mode.DEVELOPERS -> "Developers"
                UsersListFragment.Mode.ADMINISTRADORES -> "Administradores"
                UsersListFragment.Mode.MODERADORES -> "Moderadores"
                UsersListFragment.Mode.SOLICITUDES -> "Solicitudes"
                UsersListFragment.Mode.RESTABLECIMIENTOS -> getString(R.string.device_reset_tab)
            }
        }.also { it.attach() }
    }

    override fun onDestroyView() {
        mediator?.detach()
        mediator = null
        b.pager.adapter = null
        _b = null
        super.onDestroyView()
    }
}
