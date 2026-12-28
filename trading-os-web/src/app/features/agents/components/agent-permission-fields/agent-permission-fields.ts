import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, input, output } from '@angular/core';
import { isKnownPermission, PERMISSION_GROUPS, permissionLabel } from '../../agent-labels';

/** Checkboxes for the permissions of one agent on one account. It sends nothing by itself. */
@Component({
  selector: 'app-agent-permission-fields',
  imports: [NgTemplateOutlet],
  templateUrl: './agent-permission-fields.html',
  styleUrl: './agent-permission-fields.scss',
})
export class AgentPermissionFields {
  readonly selected = input.required<ReadonlySet<string>>();
  readonly granted = input<ReadonlySet<string>>(new Set());
  readonly highlightChanges = input(true);
  /** When false, granted permissions can be removed but nothing can be added. */
  readonly canAdd = input(true);
  readonly disabled = input(false);
  readonly selectedChange = output<ReadonlySet<string>>();

  readonly groups = PERMISSION_GROUPS;
  readonly unknown = computed(() =>
    [...this.granted()].filter((permission) => !isKnownPermission(permission)),
  );
  readonly permissionLabel = permissionLabel;

  toggle(permission: string): void {
    const next = new Set(this.selected());
    if (!next.delete(permission)) next.add(permission);
    this.selectedChange.emit(next);
  }

  isChanged(permission: string): boolean {
    return (
      this.highlightChanges() && this.selected().has(permission) !== this.granted().has(permission)
    );
  }

  isLocked(permission: string): boolean {
    return this.disabled() || (!this.canAdd() && !this.granted().has(permission));
  }
}
