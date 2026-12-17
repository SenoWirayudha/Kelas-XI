@extends('layouts.admin')

@section('title', 'Cast & Crew Management')
@section('page-title', 'Cast & Crew Management')
@section('page-subtitle', 'Manage actors, directors, and crew members')

@section('content')
@php
    $listReturn = \App\Support\ReturnUrl::current();
@endphp
<!-- Stats Cards -->
<div class="stat-grid mb-6">
    <div class="bg-white rounded-lg shadow p-6">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Total People</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $totalPeople])
                </div>
            </div>
            <div class="bg-blue-100 p-3 rounded-full">
                <i class="fas fa-user-friends text-blue-600 text-2xl"></i>
            </div>
        </div>
    </div>
    
    <div class="bg-white rounded-lg shadow p-6">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Actors</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $actorsCount])
                </div>
            </div>
            <div class="bg-purple-100 p-3 rounded-full">
                <i class="fas fa-theater-masks text-purple-600 text-2xl"></i>
            </div>
        </div>
    </div>
    
    <div class="bg-white rounded-lg shadow p-6">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Directors</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $directorsCount])
                </div>
            </div>
            <div class="bg-blue-100 p-3 rounded-full">
                <i class="fas fa-video text-blue-600 text-2xl"></i>
            </div>
        </div>
    </div>
    
    <div class="bg-white rounded-lg shadow p-6">
        <div class="flex items-center justify-between">
            <div>
                <p class="text-gray-500 text-sm">Writers</p>
                <div class="mt-2">
                    @include('partials.stat-number', ['value' => $writersCount])
                </div>
            </div>
            <div class="bg-green-100 p-3 rounded-full">
                <i class="fas fa-pen text-green-600 text-2xl"></i>
            </div>
        </div>
    </div>
</div>

<!-- Search & Filters -->
<div class="bg-white rounded-lg shadow p-6 mb-6">
    <div class="flex justify-between items-center mb-4">
        <h3 class="text-lg font-bold text-gray-800">Cast & Crew List</h3>
        <a href="{{ \App\Support\ReturnUrl::add(route('admin.cast-crew.add'), $listReturn) }}" class="bg-blue-600 hover:bg-blue-700 text-white px-6 py-2 rounded-lg inline-flex items-center">
            <i class="fas fa-plus mr-2"></i>
            Add Person
        </a>
    </div>
    <form method="GET" action="{{ route('admin.cast-crew.index') }}" class="flex flex-wrap gap-4">
        <div class="flex-1 min-w-[200px]">
            <div class="relative">
                <input type="text" name="search" value="{{ request('search') }}" placeholder="Search by name..." 
                       class="w-full pl-10 pr-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500">
                <i class="fas fa-search absolute left-3 top-3 text-gray-400"></i>
            </div>
        </div>
        <select name="role" class="px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500">
            <option value="all" {{ request('role') == 'all' ? 'selected' : '' }}>All Roles</option>
            <option value="Actor" {{ request('role') == 'Actor' ? 'selected' : '' }}>Actor</option>
            <option value="Director" {{ request('role') == 'Director' ? 'selected' : '' }}>Director</option>
            <option value="Writer" {{ request('role') == 'Writer' ? 'selected' : '' }}>Writer</option>
            <option value="Producer" {{ request('role') == 'Producer' ? 'selected' : '' }}>Producer</option>
            <option value="Cinematographer" {{ request('role') == 'Cinematographer' ? 'selected' : '' }}>Cinematographer</option>
            <option value="Composer" {{ request('role') == 'Composer' ? 'selected' : '' }}>Composer</option>
        </select>
        <select name="sort" class="px-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500">
            <option value="name_asc" {{ request('sort') == 'name_asc' ? 'selected' : '' }}>Sort: Name (A-Z)</option>
            <option value="name_desc" {{ request('sort') == 'name_desc' ? 'selected' : '' }}>Sort: Name (Z-A)</option>
            <option value="recent" {{ request('sort') == 'recent' ? 'selected' : '' }}>Sort: Recently Added</option>
        </select>
        <button type="submit" class="bg-blue-600 hover:bg-blue-700 text-white px-4 py-2 rounded-lg">
            <i class="fas fa-filter mr-2"></i>Filter
        </button>
    </form>
</div>

<!-- Table View Alternative -->
<div class="bg-white rounded-lg shadow overflow-hidden mb-6">
    <div class="p-6 border-b">
        <h3 class="text-lg font-bold">All Cast & Crew Members</h3>
    </div>
    <div class="overflow-x-auto">
        <table class="mv-table min-w-full divide-y divide-gray-200">
            <thead class="bg-gray-50">
                <tr>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Photo</th>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Full Name</th>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Primary Role</th>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Films Count</th>
                    <th class="px-6 py-3 text-left text-xs font-medium text-gray-500 uppercase tracking-wider">Short Bio</th>
                    <th class="px-6 py-3 text-right text-xs font-medium text-gray-500 uppercase tracking-wider">Actions</th>
                </tr>
            </thead>
            <tbody class="bg-white divide-y divide-gray-200">
                @forelse($people as $person)
                <tr class="hover:bg-gray-50">
                    <td class="px-6 py-4 whitespace-nowrap">
                        @if($person->photo_path)
                            <img src="{{ \App\Support\MediaPath::url($person->photo_path) }}" alt="{{ $person->full_name }}" class="h-12 w-12 rounded-full object-cover">
                        @else
                            <div class="w-16 h-16 bg-gray-200 rounded-lg flex items-center justify-center">
                                <i class="fas fa-user text-gray-400"></i>
                            </div>
                        @endif
                    </td>
                    <td class="px-6 py-4">
                        <div class="text-sm font-semibold text-gray-900">{{ $person->full_name }}</div>
                        <div class="text-xs text-gray-500">{{ $person->nationality ?? '-' }}</div>
                    </td>
                    <td class="px-6 py-4 whitespace-nowrap">
                        <span class="px-3 py-1 inline-flex text-xs leading-5 font-semibold rounded-full 
                            {{ $person->primary_role === 'Actor' ? 'bg-purple-100 text-purple-800' : 
                               ($person->primary_role === 'Director' ? 'bg-blue-100 text-blue-800' : 
                               ($person->primary_role === 'Writer' ? 'bg-green-100 text-green-800' : 
                               ($person->primary_role === 'Composer' ? 'bg-yellow-100 text-yellow-800' : 'bg-gray-100 text-gray-800'))) }}">
                            <i class="fas {{ $person->primary_role === 'Actor' ? 'fa-theater-masks' : ($person->primary_role === 'Director' ? 'fa-video' : ($person->primary_role === 'Writer' ? 'fa-pen' : 'fa-music')) }} mr-1"></i>
                            {{ $person->primary_role }}
                        </span>
                    </td>
                    <td class="px-6 py-4">
                        <div class="text-sm text-gray-900">{{ $person->movie_persons_count }} films</div>
                    </td>
                    <td class="px-6 py-4">
                        <div class="text-sm text-gray-600 max-w-md line-clamp-2">
                            {{ Str::limit($person->bio, 120) }}
                        </div>
                    </td>
                    <td class="px-6 py-4 whitespace-nowrap text-right text-sm font-medium">
                        <div class="flex justify-end space-x-2">
                            <a href="{{ \App\Support\ReturnUrl::add(route('admin.cast-crew.show', $person->id), $listReturn) }}" class="text-blue-600 hover:text-blue-900 px-2 py-1 rounded hover:bg-blue-50" title="View Details">
                                <i class="fas fa-eye"></i>
                            </a>
                            <a href="{{ \App\Support\ReturnUrl::add(route('admin.cast-crew.edit', $person->id), $listReturn) }}" class="text-indigo-600 hover:text-indigo-900 px-2 py-1 rounded hover:bg-indigo-50" title="Edit">
                                <i class="fas fa-edit"></i>
                            </a>
                        </div>
                    </td>
                </tr>
                @empty
                <tr>
                    <td colspan="6" class="px-6 py-12 text-center">
                        <i class="fas fa-user-friends text-gray-300 text-4xl mb-3"></i>
                        <p class="text-gray-500">No cast or crew members found.</p>
                    </td>
                </tr>
                @endforelse
            </tbody>
        </table>
    </div>
</div>

<!-- Pagination -->
@if($people->hasPages())
<div class="mt-6 flex justify-between items-center">
    <p class="text-sm text-gray-600">
        Showing {{ $people->firstItem() }} to {{ $people->lastItem() }} of {{ $people->total() }} results
    </p>
    <div class="flex space-x-2">
        {{ $people->links() }}
    </div>
</div>
@endif
@endsection
