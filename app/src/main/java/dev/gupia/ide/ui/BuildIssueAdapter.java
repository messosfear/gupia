package dev.gupia.ide.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import dev.gupia.ide.R;
import dev.gupia.ide.build.BuildIssue;

public final class BuildIssueAdapter extends RecyclerView.Adapter<BuildIssueAdapter.Holder> {

    public interface Listener {
        void onIssueClicked(BuildIssue issue);
    }

    private final List<BuildIssue> issues = new ArrayList<>();
    private final Listener listener;

    public BuildIssueAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setIssues(List<BuildIssue> values) {
        issues.clear();
        if (values != null) {
            issues.addAll(values);
        }
        notifyDataSetChanged();
    }

    public void add(BuildIssue issue) {
        if (issue == null) {
            return;
        }
        issues.add(issue);
        notifyItemInserted(issues.size() - 1);
    }

    public int size() {
        return issues.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_build_issue, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        BuildIssue issue = issues.get(position);
        boolean error = issue.severity == BuildIssue.Severity.ERROR;
        holder.severity.setText(error ? "ERROR" : "WARNING");
        holder.severity.setTextColor(ContextCompat.getColor(holder.itemView.getContext(),
                error ? R.color.gupia_error : R.color.gupia_warning));
        holder.message.setText(issue.displayMessage());
        String location = issue.location();
        holder.location.setText(location);
        holder.location.setVisibility(location.isEmpty() ? View.GONE : View.VISIBLE);
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onIssueClicked(issue);
            }
        });
    }

    @Override
    public int getItemCount() {
        return issues.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView severity;
        final TextView message;
        final TextView location;

        Holder(View view) {
            super(view);
            severity = view.findViewById(R.id.issue_severity);
            message = view.findViewById(R.id.issue_message);
            location = view.findViewById(R.id.issue_location);
        }
    }
}
