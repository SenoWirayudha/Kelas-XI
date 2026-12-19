package com.komputerkit.moview.ui.profile

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.komputerkit.moview.databinding.FragmentLoginHistoryBinding
import com.komputerkit.moview.util.ErrorMessage
import com.komputerkit.moview.util.SkeletonLoader
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.util.showSnackbar

/**
 * "Riwayat Login" (Setting tab): the signed-in user's 20 newest successful
 * logins. Skeleton shimmer while loading, the empty text when there is none,
 * and failures through the app's shared Snackbar.
 */
class LoginHistoryFragment : Fragment() {

    private var _binding: FragmentLoginHistoryBinding? = null
    private val binding get() = _binding!!

    private val viewModel: LoginHistoryViewModel by viewModels()
    private lateinit var adapter: LoginHistoryAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLoginHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnBack.setOnClickListener { findNavController().navigateUp() }

        adapter = LoginHistoryAdapter()
        binding.rvHistory.layoutManager = LinearLayoutManager(requireContext())
        binding.rvHistory.adapter = adapter

        // Start the request before observing so the skeleton is the first
        // state the observers see (no flash of the empty state).
        viewModel.load()
        observeViewModel()
    }

    private fun observeViewModel() {
        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (_binding == null) return@observe
            if (loading == true) {
                binding.tvEmpty.visibility = View.GONE
                SkeletonLoader.show(binding.layoutSkeleton, binding.rvHistory)
            } else if (loading == false) {
                SkeletonLoader.hide(binding.layoutSkeleton, binding.rvHistory)
                val empty = viewModel.history.value.isNullOrEmpty()
                binding.tvEmpty.visibility = if (empty) View.VISIBLE else View.GONE
            }
        }

        viewModel.history.observe(viewLifecycleOwner) { list ->
            adapter.submitList(list)
        }

        viewModel.error.observe(viewLifecycleOwner) { error ->
            if (error == null || _binding == null) return@observe
            ErrorMessage.fromApi(error, "Gagal memuat riwayat login. Coba lagi.")?.let { message ->
                showSnackbar(message, SnackbarType.ERROR)
            }
            viewModel.errorShown()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
