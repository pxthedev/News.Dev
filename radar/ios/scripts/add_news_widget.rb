# Adiciona ao Runner.xcodeproj a extensão de widget (ios/NewsWidget) e a embute
# no app. Idempotente: se o alvo já existir, não faz nada.
#
# Roda no workflow do IPA (macOS) antes do `flutter build ios`; localmente:
#   gem install xcodeproj && ruby ios/scripts/add_news_widget.rb
require 'xcodeproj'

ROOT = File.expand_path('..', __dir__)
project = Xcodeproj::Project.open(File.join(ROOT, 'Runner.xcodeproj'))
TARGET = 'NewsWidgetExtension'

if project.targets.any? { |t| t.name == TARGET }
  puts "#{TARGET} já está no projeto."
  exit 0
end

app = project.targets.find { |t| t.name == 'Runner' } or abort('Alvo Runner não encontrado')
app_bundle = app.build_configurations.first.build_settings['PRODUCT_BUNDLE_IDENTIFIER'] || 'app.radar.radar'

widget = project.new_target(:app_extension, TARGET, :ios, '15.0', nil, :swift)

group = project.main_group.find_subpath('NewsWidget', true)
group.set_source_tree('<group>')
group.set_path('NewsWidget')
widget.add_file_references([group.new_reference('NewsWidget.swift')])
group.new_reference('Info.plist')
widget.add_system_frameworks(%w[WidgetKit SwiftUI])

app.build_configurations.each do |app_config|
  config = widget.build_configurations.find { |c| c.name == app_config.name } ||
           widget.add_build_configuration(app_config.name, app_config.type)
  # Mesmo xcconfig do app: traz FLUTTER_BUILD_NAME/NUMBER para a versão.
  config.base_configuration_reference = app_config.base_configuration_reference
  s = config.build_settings
  s['PRODUCT_BUNDLE_IDENTIFIER'] = "#{app_bundle}.NewsWidget"
  s['PRODUCT_NAME'] = '$(TARGET_NAME)'
  s['INFOPLIST_FILE'] = 'NewsWidget/Info.plist'
  s['GENERATE_INFOPLIST_FILE'] = 'NO'
  s['SWIFT_VERSION'] = '5.0'
  s['IPHONEOS_DEPLOYMENT_TARGET'] = '15.0'
  s['TARGETED_DEVICE_FAMILY'] = '1,2'
  s['SKIP_INSTALL'] = 'YES'
  s['APPLICATION_EXTENSION_API_ONLY'] = 'YES'
  s['LD_RUNPATH_SEARCH_PATHS'] = ['$(inherited)', '@executable_path/Frameworks',
                                  '@executable_path/../../Frameworks']
  s['CODE_SIGN_STYLE'] = 'Automatic'
  s['DEVELOPMENT_TEAM'] = app_config.build_settings['DEVELOPMENT_TEAM'] if app_config.build_settings['DEVELOPMENT_TEAM']
end

# Embute a extensão em Runner.app/PlugIns. A fase precisa vir antes do
# "Thin Binary" do Flutter, senão o Xcode acusa ciclo de dependências.
embed = app.new_copy_files_build_phase('Embed Foundation Extensions')
embed.symbol_dst_subfolder_spec = :plug_ins
file = embed.add_file_reference(widget.product_reference, true)
file.settings = { 'ATTRIBUTES' => ['RemoveHeadersOnCopy'] }
app.build_phases.delete(embed)
thin = app.build_phases.index { |p| p.respond_to?(:name) && p.name == 'Thin Binary' }
app.build_phases.insert(thin || app.build_phases.length, embed)

app.add_dependency(widget)
project.save
puts "#{TARGET} adicionado ao projeto (#{app_bundle}.NewsWidget)."
