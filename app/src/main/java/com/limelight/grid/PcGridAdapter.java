package com.limelight.grid;

import android.content.Context;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.card.MaterialCardView;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.utils.ComputerDisplayNameHelper;

import java.util.Collections;
import java.util.Comparator;

public class PcGridAdapter extends GenericGridAdapter<PcView.ComputerObject> {

    public PcGridAdapter(Context context, PreferenceConfiguration prefs) {
        super(context, getLayoutIdForPreferences(prefs));
    }

    private static int getLayoutIdForPreferences(PreferenceConfiguration prefs) {
        return R.layout.pc_grid_item;
    }

    public void updateLayoutWithPreferences(Context context, PreferenceConfiguration prefs) {
        // This will trigger the view to reload with the new layout
        setLayoutId(getLayoutIdForPreferences(prefs));
    }

    public void addComputer(PcView.ComputerObject computer) {
        itemList.add(computer);
        sortList();
    }

    private void sortList() {
        Collections.sort(itemList, new Comparator<PcView.ComputerObject>() {
            @Override
            public int compare(PcView.ComputerObject lhs, PcView.ComputerObject rhs) {
                String leftName = ComputerDisplayNameHelper.getDisplayName(context, lhs.details);
                String rightName = ComputerDisplayNameHelper.getDisplayName(context, rhs.details);
                return leftName.toLowerCase().compareTo(rightName.toLowerCase());
            }
        });
    }

    public void sortAndNotify() {
        sortList();
        notifyDataSetChanged();
    }

    public boolean removeComputer(PcView.ComputerObject computer) {
        return itemList.remove(computer);
    }

    private String resolveAddressLabel(ComputerDetails details) {
        if (details.activeAddress != null) {
            return details.activeAddress.address;
        }
        if (details.localAddress != null) {
            return details.localAddress.address;
        }
        if (details.manualAddress != null) {
            return details.manualAddress.address;
        }
        if (details.remoteAddress != null) {
            return details.remoteAddress.address;
        }
        return null;
    }

    @Override
    public void populateView(View parentView, ImageView imgView, ProgressBar prgView, TextView txtView, ImageView overlayView, PcView.ComputerObject obj) {
        ComputerDetails details = obj.details;
        MaterialCardView card = parentView instanceof MaterialCardView
                ? (MaterialCardView) parentView
                : parentView.findViewById(R.id.pc_card);
        View iconContainer = parentView.findViewById(R.id.pc_icon_container);
        TextView subtitleView = parentView.findViewById(R.id.pc_subtitle);
        View statusChip = parentView.findViewById(R.id.pc_status_chip);
        View statusDot = parentView.findViewById(R.id.pc_status_dot);
        TextView statusText = parentView.findViewById(R.id.pc_status_text);
        TextView actionPill = parentView.findViewById(R.id.pc_action_pill);

        txtView.setText(ComputerDisplayNameHelper.getDisplayName(context, details));
        String address = resolveAddressLabel(details);

        if (details.state == ComputerDetails.State.ONLINE &&
                details.pairState == PairingManager.PairState.PAIRED) {
            card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.velvet_surface_container_high));
            card.setStrokeColor(ContextCompat.getColor(context, R.color.velvet_featured_stroke));
            iconContainer.setBackgroundResource(R.drawable.bg_velvet_tile_online);
            imgView.setImageResource(R.drawable.ic_velvet_computer);
            imgView.setVisibility(View.VISIBLE);
            imgView.setAlpha(1.0f);
            overlayView.setVisibility(View.GONE);
            prgView.setVisibility(View.INVISIBLE);

            txtView.setTextColor(ContextCompat.getColor(context, R.color.velvet_on_surface));
            if (details.runningGameId != 0) {
                subtitleView.setText(address != null
                        ? address + " · " + context.getString(R.string.velvet_apps_running)
                        : context.getString(R.string.velvet_apps_running));
            } else {
                subtitleView.setText(address != null ? address : context.getString(R.string.velvet_status_online_paired));
            }

            statusChip.setBackgroundResource(R.drawable.bg_velvet_pill_online);
            statusDot.setVisibility(View.VISIBLE);
            statusText.setText(R.string.velvet_status_online_paired);
            statusText.setTextColor(ContextCompat.getColor(context, R.color.velvet_status_online_fg));

            actionPill.setVisibility(View.VISIBLE);
            actionPill.setBackgroundResource(R.drawable.bg_velvet_action_filled);
            actionPill.setText(R.string.velvet_action_open_library);
            actionPill.setTextColor(ContextCompat.getColor(context, R.color.velvet_on_primary));
        }
        else if (details.state == ComputerDetails.State.ONLINE &&
                details.pairState == PairingManager.PairState.NOT_PAIRED) {
            card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.velvet_surface_container));
            card.setStrokeColor(ContextCompat.getColor(context, R.color.velvet_outline_variant));
            iconContainer.setBackgroundResource(R.drawable.bg_velvet_tile_pair);
            imgView.setVisibility(View.INVISIBLE);
            overlayView.setImageResource(R.drawable.ic_velvet_lock);
            overlayView.setAlpha(1.0f);
            overlayView.setVisibility(View.VISIBLE);
            prgView.setVisibility(View.INVISIBLE);

            txtView.setTextColor(ContextCompat.getColor(context, R.color.velvet_on_surface));
            subtitleView.setText(address != null
                    ? address + " · " + context.getString(R.string.velvet_subtitle_pairing_pending)
                    : context.getString(R.string.velvet_subtitle_pairing_pending));

            statusChip.setBackgroundResource(R.drawable.bg_velvet_pill_pair);
            statusDot.setVisibility(View.GONE);
            statusText.setText(R.string.velvet_status_unpaired);
            statusText.setTextColor(ContextCompat.getColor(context, R.color.velvet_status_pair_fg));

            actionPill.setVisibility(View.VISIBLE);
            actionPill.setBackgroundResource(R.drawable.bg_velvet_action_tonal);
            actionPill.setText(R.string.velvet_action_pair);
            actionPill.setTextColor(ContextCompat.getColor(context, R.color.velvet_on_surface));
        }
        else if (details.state == ComputerDetails.State.UNKNOWN) {
            card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.velvet_surface_container));
            card.setStrokeColor(ContextCompat.getColor(context, R.color.velvet_outline_variant));
            iconContainer.setBackgroundResource(R.drawable.bg_velvet_tile_offline);
            imgView.setVisibility(View.INVISIBLE);
            overlayView.setVisibility(View.GONE);
            prgView.setVisibility(View.VISIBLE);

            txtView.setTextColor(ContextCompat.getColor(context, R.color.velvet_on_surface));
            subtitleView.setText(address != null ? address : context.getString(R.string.velvet_subtitle_searching_hint));

            statusChip.setBackgroundResource(R.drawable.bg_velvet_pill_offline);
            statusDot.setVisibility(View.GONE);
            statusText.setText(R.string.velvet_status_searching);
            statusText.setTextColor(ContextCompat.getColor(context, R.color.velvet_status_offline_fg));

            actionPill.setVisibility(View.GONE);
        }
        else {
            card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.velvet_surface_container_low));
            card.setStrokeColor(ContextCompat.getColor(context, R.color.velvet_outline_variant));
            iconContainer.setBackgroundResource(R.drawable.bg_velvet_tile_offline);
            imgView.setVisibility(View.INVISIBLE);
            overlayView.setImageResource(R.drawable.ic_velvet_offline);
            overlayView.setAlpha(0.85f);
            overlayView.setVisibility(View.VISIBLE);
            prgView.setVisibility(View.INVISIBLE);

            txtView.setTextColor(ContextCompat.getColor(context, R.color.velvet_on_surface_variant));
            subtitleView.setText(R.string.velvet_subtitle_offline_hint);

            statusChip.setBackgroundResource(R.drawable.bg_velvet_pill_offline);
            statusDot.setVisibility(View.GONE);
            statusText.setText(R.string.velvet_status_offline);
            statusText.setTextColor(ContextCompat.getColor(context, R.color.velvet_status_offline_fg));

            actionPill.setVisibility(View.VISIBLE);
            actionPill.setBackgroundResource(R.drawable.bg_velvet_action_tonal);
            actionPill.setText(R.string.velvet_action_options);
            actionPill.setTextColor(ContextCompat.getColor(context, R.color.velvet_on_surface_variant));
        }
    }
}
