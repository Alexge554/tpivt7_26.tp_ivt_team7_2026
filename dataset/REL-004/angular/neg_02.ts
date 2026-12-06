import { Component, OnInit } from '@angular/core';
import { HttpClient } from '@angular/common/http';

type Profile = { name: string; email: string };

@Component({
  selector: 'app-profile',
  templateUrl: './profile.component.html',
})
export class ProfileComponent implements OnInit {
  profile?: Profile;

  constructor(private http: HttpClient) {}

  ngOnInit() {
    this.http.get<Profile>('/api/v1/me').subscribe(profile => this.profile = profile);
  }
}
