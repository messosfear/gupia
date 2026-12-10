package dev.gupia.ide.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import dev.gupia.ide.R;
import dev.gupia.ide.project.ProjectEntry;

public final class ProjectListAdapter extends RecyclerView.Adapter<ProjectListAdapter.Holder> {

    public interface Listener {
        void onOpen(ProjectEntry entry);

        void onLongPress(ProjectEntry entry);
    }

    private final List<ProjectEntry> items = new ArrayList<>();
    private final Listener listener;
    private final DateFormat dateFormat = DateFormat.getDateTimeInstance(
            DateFormat.MEDIUM, DateFormat.SHORT);

    public ProjectListAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<ProjectEntry> entries) {
        items.clear();
        items.addAll(entries);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_project, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ProjectEntry entry = items.get(position);
        holder.name.setText(entry.name);
        holder.type.setText(entry.type.label);
        holder.path.setText(entry.root.getAbsolutePath());
        holder.meta.setText("Modified " + dateFormat.format(new Date(entry.modified)));
        holder.itemView.setOnClickListener(v -> listener.onOpen(entry));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onLongPress(entry);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView type;
        final TextView path;
        final TextView meta;

        Holder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.project_name);
            type = itemView.findViewById(R.id.project_type);
            path = itemView.findViewById(R.id.project_path);
            meta = itemView.findViewById(R.id.project_meta);
        }
    }
}
