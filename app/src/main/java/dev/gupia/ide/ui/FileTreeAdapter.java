package dev.gupia.ide.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import dev.gupia.ide.R;
import dev.gupia.ide.util.FileUtils;
import dev.gupia.ide.util.UiUtils;

public final class FileTreeAdapter extends RecyclerView.Adapter<FileTreeAdapter.Holder> {

    public interface Listener {
        void onFile(File file);

        void onFileLongPress(File file);
    }

    private final Listener listener;
    private final List<Node> nodes = new ArrayList<>();
    private final Set<String> expanded = new HashSet<>();
    private File root;

    public FileTreeAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setRoot(File root) {
        this.root = root;
        expanded.clear();
        if (root != null) {
            expanded.add(root.getAbsolutePath());
        }
        rebuild();
    }

    public void refresh() {
        rebuild();
    }

    public File root() {
        return root;
    }

    private void rebuild() {
        nodes.clear();
        if (root != null && root.isDirectory()) {
            addChildren(root, 0);
        }
        notifyDataSetChanged();
    }

    private void addChildren(File dir, int depth) {
        for (File child : FileUtils.listSorted(dir)) {
            if (shouldHide(child)) {
                continue;
            }
            Node node = new Node(child, depth, expanded.contains(child.getAbsolutePath()));
            nodes.add(node);
            if (node.directory && node.expanded) {
                addChildren(child, depth + 1);
            }
        }
    }

    private boolean shouldHide(File file) {
        String name = file.getName();
        if (name.equals(".gupia") || name.equals(".git") || name.equals(".gradle")
                || name.equals("build") || name.equals("bin") || name.equals("gen")) {
            return true;
        }
        return file.isHidden() && !name.equals(".classpath") && !name.equals(".project");
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_file, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Node node = nodes.get(position);
        holder.name.setText(node.file.getName());
        int padding = UiUtils.dp(holder.itemView.getContext(), 8 + node.depth * 14);
        holder.itemView.setPadding(padding, 0, UiUtils.dp(holder.itemView.getContext(), 8), 0);
        if (node.directory) {
            holder.chevron.setVisibility(View.VISIBLE);
            holder.chevron.setImageResource(node.expanded
                    ? R.drawable.ic_chevron_down : R.drawable.ic_chevron_right);
            holder.icon.setImageResource(R.drawable.ic_folder);
        } else {
            holder.chevron.setVisibility(View.INVISIBLE);
            holder.icon.setImageResource(iconFor(node.file));
        }
        holder.itemView.setOnClickListener(v -> {
            if (node.directory) {
                String path = node.file.getAbsolutePath();
                if (expanded.contains(path)) {
                    expanded.remove(path);
                } else {
                    expanded.add(path);
                }
                rebuild();
            } else {
                listener.onFile(node.file);
            }
        });
        holder.itemView.setOnLongClickListener(v -> {
            listener.onFileLongPress(node.file);
            return true;
        });
    }

    private int iconFor(File file) {
        String ext = FileUtils.extension(file.getName());
        switch (ext) {
            case "java":
                return R.drawable.ic_file_java;
            case "xml":
                return R.drawable.ic_file_xml;
            case "gradle":
                return R.drawable.ic_file_gradle;
            default:
                return R.drawable.ic_file;
        }
    }

    @Override
    public int getItemCount() {
        return nodes.size();
    }

    private static final class Node {
        final File file;
        final int depth;
        final boolean directory;
        final boolean expanded;

        Node(File file, int depth, boolean expanded) {
            this.file = file;
            this.depth = depth;
            this.directory = file.isDirectory();
            this.expanded = expanded;
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView chevron;
        final ImageView icon;
        final TextView name;

        Holder(@NonNull View itemView) {
            super(itemView);
            chevron = itemView.findViewById(R.id.chevron);
            icon = itemView.findViewById(R.id.file_icon);
            name = itemView.findViewById(R.id.file_name);
        }
    }
}
