import { Observable, switchMap } from 'rxjs';

export function nestedSubscriptions(
  ids$: Observable<number>,
  loadUser: (id: number) => Observable<string>,
  render: (name: string) => void,
): void {
  ids$.subscribe(id => {
    loadUser(id).subscribe(render);
  });
}

export function composedSubscription(
  ids$: Observable<number>,
  loadUser: (id: number) => Observable<string>,
  render: (name: string) => void,
): void {
  ids$.pipe(switchMap(loadUser)).subscribe(render);
}
