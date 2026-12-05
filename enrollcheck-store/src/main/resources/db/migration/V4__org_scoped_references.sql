-- TI-01 defence in depth: a review run or a finding mark can only point at a packet of its own organization, and a
-- finding carries at most one mark of each kind (the web app's duplicate check no longer depends on one instance).
-- Additive only (DR-11): V3 stays as released.

alter table packets add constraint packets_org_id unique (org_id, id);

alter table review_runs drop constraint review_runs_packet_id_fkey;
alter table review_runs add constraint review_runs_packet foreign key (org_id, packet_id)
  references packets (org_id, id);

alter table finding_marks drop constraint finding_marks_packet_id_fkey;
alter table finding_marks add constraint finding_marks_packet foreign key (org_id, packet_id)
  references packets (org_id, id);
alter table finding_marks add constraint finding_marks_once unique (org_id, packet_id, kind, finding_id);
