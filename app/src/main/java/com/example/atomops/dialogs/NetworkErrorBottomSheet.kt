package com.example.atomops.dialogs

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.example.atomops.R
import com.example.atomops.databinding.DialogNetworkErrorBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class NetworkErrorBottomSheet(
    private val onRetry: () -> Unit
) : BottomSheetDialogFragment() {

    private var _binding: DialogNetworkErrorBinding? = null
    private val binding get() = _binding!!

    override fun getTheme(): Int = R.style.NetworkSheetTheme

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogNetworkErrorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnOk.setOnClickListener { dismiss() }

        binding.btnRetry.setOnClickListener {
            dismiss()
            onRetry()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "NetworkErrorBottomSheet"
    }
}